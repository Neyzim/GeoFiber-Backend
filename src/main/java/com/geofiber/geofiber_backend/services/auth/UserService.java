package com.geofiber.geofiber_backend.services.auth;

import com.geofiber.geofiber_backend.entities.tenant.TenantEntity;
import com.geofiber.geofiber_backend.entities.tenant.TenantMembershipEntity;
import com.geofiber.geofiber_backend.repositories.tenant.TenantMembershipRepository;
import com.geofiber.geofiber_backend.repositories.tenant.TenantRepository;
import com.geofiber.geofiber_backend.dto.platform.PlatformUserResponse;
import com.geofiber.geofiber_backend.dto.user.CreateUserResponse;
import com.geofiber.geofiber_backend.dto.user.UserResponse;
import com.geofiber.geofiber_backend.enums.tenant.TenantKindEnum;
import com.geofiber.geofiber_backend.services.audit.AuditSwitch;
import com.geofiber.geofiber_backend.services.common.ServiceErrors;

import com.geofiber.geofiber_backend.entities.user.AppUserEntity;
import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;
import com.geofiber.geofiber_backend.repositories.user.AppUserRepository;
import com.geofiber.geofiber_backend.repositories.user.RefreshTokenRepository;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.UUID;

import static com.geofiber.geofiber_backend.services.common.ServiceErrors.badRequest;
import static com.geofiber.geofiber_backend.services.common.ServiceErrors.conflict;

@Service
@Transactional
public class UserService {
    static final int MIN_PASSWORD_LENGTH = 8;

    /** Tabelas cujo criador pode estar vazio em linhas anteriores à V8. Nomes fixos, nunca vindos do usuário. */
    private static final List<String> OWNED_TABLES = List.of("network_box", "network_cable", "network_olt", "customer");

    private final AppUserRepository users;
    private final RefreshTokenRepository tokens;
    private final PasswordEncoder passwordEncoder;
    private final JdbcTemplate jdbc;
    private final TenantRepository tenants;
    private final TenantMembershipRepository memberships;
    private final AuditSwitch audit;

    public UserService(AppUserRepository users, RefreshTokenRepository tokens,
                       PasswordEncoder passwordEncoder, JdbcTemplate jdbc,
                       TenantRepository tenants, TenantMembershipRepository memberships, AuditSwitch audit) {
        this.audit = audit;
        this.tenants = tenants;
        this.memberships = memberships;
        this.users = users;
        this.tokens = tokens;
        this.passwordEncoder = passwordEncoder;
        this.jdbc = jdbc;
    }

    static final String DEMO_ACCOUNT = "Este e-mail é de uma conta de demonstração. Use outro e-mail.";

    /**
     * Cadastra um membro no provedor. E-mail novo: cria o usuário. E-mail que já existe (de outro
     * provedor): só cria o vínculo, sem mudar nome nem senha. Em provedor de demonstração, e-mail
     * existente é recusado, para não pendurar uma conta real num sandbox. Em provedor de verdade,
     * conta que só existe em demonstrações também é recusada: a senha dela foi escolhida por um
     * visitante anônimo, que tomaria a conta quando o provedor a vinculasse.
     */
    public CreateUserResponse addMember(UUID tenantId, String name, String email, String rawPassword,
                                        UserRoleEnum role) {
        TenantEntity tenant = tenants.findById(tenantId).orElseThrow(ServiceErrors.notFound("Tenant"));
        Optional<AppUserEntity> existing = users.findByEmailIgnoreCase(email);
        if (existing.isEmpty()) {
            AppUserEntity user = create(name, email, rawPassword);
            return new CreateUserResponse(UserResponse.from(addMembership(user, tenant, role)), false);
        }
        AppUserEntity user = existing.get();
        if (memberships.findByUserIdAndTenantId(user.getId(), tenantId).isPresent()) {
            throw conflict("Este usuário já está neste provedor.");
        }
        if (tenant.getKind() == TenantKindEnum.SANDBOX) {
            throw conflict("Na demonstração só dá para cadastrar e-mails novos.");
        }
        if (!user.isPlatformAdmin() && memberships.countByUserIdAndTenantKind(user.getId(), TenantKindEnum.STANDARD) == 0) {
            throw conflict(DEMO_ACCOUNT);
        }
        return new CreateUserResponse(UserResponse.from(addMembership(user, tenant, role)), true);
    }

    /**
     * Ativa ou desativa o vínculo com o provedor. Não revoga refresh tokens: o filtro e o refresh conferem o
     * vínculo, então o acesso a este provedor cai na hora. Revogar faria o token reapresentado parecer roubo e
     * derrubaria as sessões da pessoa nos outros provedores.
     */
    public TenantMembershipEntity setMemberActive(UUID actorId, UUID tenantId, UUID userId, boolean active) {
        TenantMembershipEntity membership = member(tenantId, userId);
        if (!active && actorId.equals(userId)) {
            throw conflict("Você não pode desativar a própria conta.");
        }
        membership.setActive(active);
        return membership;
    }

    /** Muda o papel do vínculo. O administrador não muda o próprio papel (evita provedor sem administrador). */
    public TenantMembershipEntity setMemberRole(UUID actorId, UUID tenantId, UUID userId, UserRoleEnum role) {
        TenantMembershipEntity membership = member(tenantId, userId);
        if (actorId.equals(userId)) {
            throw conflict("Você não pode mudar o próprio papel.");
        }
        // O token com o papel antigo deixa de valer no filtro; o refresh emite um com o papel novo.
        membership.setRole(role);
        return membership;
    }

    /**
     * Troca a senha de um membro e encerra as sessões dele. Só vale para quem trabalha apenas para
     * este provedor: a senha é da pessoa, não do provedor.
     */
    public void resetPassword(UUID tenantId, UUID userId, String rawPassword) {
        AppUserEntity user = member(tenantId, userId).getUser();
        if (memberships.countByUserIdAndTenantIdNot(userId, tenantId) > 0) {
            throw conflict("Este usuário também trabalha para outro provedor; só ele pode trocar a própria senha.");
        }
        validatePassword(rawPassword);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        revokeSessions(user.getId());
    }

    /** Contas por nome, cada uma com os vínculos (dono da plataforma). Duas consultas, sem N+1. */
    @Transactional(readOnly = true)
    public List<PlatformUserResponse> listAccounts() {
        Map<UUID, List<TenantMembershipEntity>> byUser = memberships.findAllWithTenant().stream()
            .collect(Collectors.groupingBy(membership -> membership.getUser().getId()));
        return users.findAllByOrderByNameAsc().stream()
            .map(user -> PlatformUserResponse.from(user, byUser.getOrDefault(user.getId(), List.of())))
            .toList();
    }

    /**
     * Bloqueia ou desbloqueia a conta inteira (dono da plataforma). Bloqueada, a pessoa não entra em
     * nenhum provedor e as sessões caem na hora. Não vale para a própria conta.
     */
    public PlatformUserResponse setAccountActive(UUID actorId, UUID userId, boolean active) {
        if (!active && actorId.equals(userId)) {
            throw conflict("Você não pode bloquear a própria conta.");
        }
        AppUserEntity user = account(userId);
        user.setActive(active);
        if (!active) {
            revokeSessions(userId);
        }
        return PlatformUserResponse.from(user, memberships.findAllWithTenantByUserId(userId));
    }

    /** Troca a senha de qualquer conta (dono da plataforma) e encerra as sessões. */
    public void resetAccountPassword(UUID userId, String rawPassword) {
        AppUserEntity user = account(userId);
        validatePassword(rawPassword);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        revokeSessions(userId);
    }

    private AppUserEntity account(UUID userId) {
        return users.findById(userId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuário não encontrado."));
    }

    private TenantMembershipEntity member(UUID tenantId, UUID userId) {
        return memberships.findByUserIdAndTenantId(userId, tenantId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuário não encontrado."));
    }

    @Transactional(readOnly = true)
    public AppUserEntity findById(UUID id) {
        return users.findById(id).orElseThrow(() ->
            new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuário não encontrado."));
    }

    private void revokeSessions(UUID userId) {
        tokens.revokeAllByUserId(userId, Instant.now());
    }

    private static void validatePassword(String rawPassword) {
        if (rawPassword == null || rawPassword.length() < MIN_PASSWORD_LENGTH) {
            throw badRequest("A senha precisa ter pelo menos " + MIN_PASSWORD_LENGTH + " caracteres.");
        }
    }

    @Transactional(readOnly = true)
    public long count() {
        return users.count();
    }

    /** Cria a conta (sem vínculo com provedor). */
    public AppUserEntity create(String name, String email, String rawPassword) {
        validatePassword(rawPassword);
        if (users.findByEmailIgnoreCase(email).isPresent()) {
            throw conflict("E-mail já cadastrado.");
        }
        AppUserEntity user = new AppUserEntity();
        user.setName(name);
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        return users.save(user);
    }

    /** Vincula ao provedor inicial (V9), se ele existe e o vínculo ainda não. */
    public void joinInitialTenant(UUID userId, UserRoleEnum role) {
        AppUserEntity user = findById(userId);
        tenants.findById(TenantEntity.INITIAL_ID)
            .filter(tenant -> memberships.findActive(userId, tenant.getId()).isEmpty())
            .ifPresent(tenant -> addMembership(user, tenant, role));
    }

    /** Vincula o usuário ao provedor com o papel indicado. */
    public TenantMembershipEntity addMembership(AppUserEntity user, TenantEntity tenant, UserRoleEnum role) {
        TenantMembershipEntity membership = new TenantMembershipEntity();
        membership.setUser(user);
        membership.setTenant(tenant);
        membership.setRole(role);
        return memberships.save(membership);
    }

    @Transactional(readOnly = true)
    public Optional<AppUserEntity> findByEmail(String email) {
        return users.findByEmailIgnoreCase(email);
    }

    /** Marca o usuário como dono da plataforma (idempotente). */
    public void grantPlatformAdmin(UUID userId) {
        findById(userId).setPlatformAdmin(true);
    }

    /** Garante o provedor inicial ("Provedor principal"), onde entra o primeiro administrador. */
    public void ensureInitialTenant() {
        if (!tenants.existsById(TenantEntity.INITIAL_ID)) {
            TenantEntity tenant = new TenantEntity();
            tenant.setId(TenantEntity.INITIAL_ID);
            tenant.setName("Provedor principal");
            tenants.save(tenant);
        }
    }

    /** Membros (vínculos) do provedor, por nome, com o papel e a situação do vínculo. */
    @Transactional(readOnly = true)
    public List<TenantMembershipEntity> listMembers(UUID tenantId) {
        return memberships.findByTenantIdOrderByUserNameAsc(tenantId);
    }

    @Transactional(readOnly = true)
    public Optional<TenantMembershipEntity> membership(UUID userId, UUID tenantId) {
        return memberships.findByUserIdAndTenantId(userId, tenantId);
    }

    /**
     * Atribui ao usuário as linhas sem criador (criadas antes do controle de acesso). Ajuste do sistema na
     * subida, fora do histórico de alterações.
     */
    public void adoptLegacyRows(UUID ownerId) {
        audit.offForCurrentTransaction();
        for (String table : OWNED_TABLES) {
            jdbc.update("UPDATE " + table + " SET created_by = ? WHERE created_by IS NULL", ownerId);
        }
    }
}
