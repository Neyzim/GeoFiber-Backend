package com.geofiber.geofiber_backend.services.audit;

import com.geofiber.geofiber_backend.dto.audit.AuditDetailResponse;
import com.geofiber.geofiber_backend.dto.audit.AuditEntryResponse;
import com.geofiber.geofiber_backend.dto.audit.AuditItemResponse;
import com.geofiber.geofiber_backend.dto.audit.AuditMainItemResponse;
import com.geofiber.geofiber_backend.dto.audit.AuditPageResponse;
import com.geofiber.geofiber_backend.dto.audit.AuditUserResponse;
import com.geofiber.geofiber_backend.enums.audit.AuditActionEnum;
import com.geofiber.geofiber_backend.services.common.ServiceErrors;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.text.Normalizer;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Leitura do histórico de alterações ({@code audit_change}, gravado pelos gatilhos da V16). Uma entrada é
 * uma transação; o item principal é o de maior nível (o primeiro da ordem) em {@link AuditKinds}. Sempre filtra pelo provedor da
 * sessão (a RLS também filtra).
 */
@Service
@Transactional(readOnly = true)
public class AuditService {
    /** Colunas que não vão para before/after: provedor, autor, carimbo e geometria (que vai em geometry). */
    private static final Set<String> HIDDEN_COLUMNS = Set.of("tenant_id", "created_by", "created_at", "geom");
    private static final String GEOMETRY_COLUMN = "geom";
    private static final Pattern SNAKE = Pattern.compile("_([a-z0-9])");

    /** Letras acentuadas e as mesmas sem acento, para a busca por nome sem acento no banco. */
    private static final String ACCENTED = "áàâãäåéèêëíìîïóòôõöúùûüçñýÿÁÀÂÃÄÅÉÈÊËÍÌÎÏÓÒÔÕÖÚÙÛÜÇÑÝ";
    private static final String PLAIN = stripAccents(ACCENTED);

    private final NamedParameterJdbcTemplate jdbc;
    private final JsonMapper json;

    public AuditService(NamedParameterJdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public AuditPageResponse list(UUID tenantId, AuditQuery query) {
        MapSqlParameterSource params = new MapSqlParameterSource("tenant", tenantId)
            .addValue("limit", query.size() + 1)
            .addValue("offset", (long) query.page() * query.size());
        String search = normalizedSearch(query.q());

        StringBuilder rowFilter = new StringBuilder();
        if (query.from() != null) {
            rowFilter.append(" AND change.changed_at >= :from");
            params.addValue("from", query.from());
        }
        if (query.to() != null) {
            rowFilter.append(" AND change.changed_at < :to");
            params.addValue("to", query.to());
        }
        if (query.userId() != null) {
            rowFilter.append(" AND change.user_id = :userId");
            params.addValue("userId", query.userId());
        }
        StringBuilder txFilter = new StringBuilder();
        if (query.itemId() != null) {
            // Pré-filtro por índice (GIN em scope_ids); o item principal ainda sai de todas as linhas da transação.
            rowFilter.append(" AND change.tx_id IN (SELECT hit.tx_id FROM audit_change hit WHERE hit.tenant_id = :tenant"
                + " AND hit.scope_ids @> ARRAY[CAST(:itemId AS uuid)])");
            params.addValue("itemId", query.itemId());
        }
        if (search != null) {
            txFilter.append(" AND bool_or(search LIKE :search ESCAPE '\\')");
            params.addValue("search", search).addValue("accented", ACCENTED).addValue("plain", PLAIN);
        }
        StringBuilder entryFilter = new StringBuilder();
        if (query.kind() != null) {
            entryFilter.append(" AND tx.main_level = :level");
            params.addValue("level", AuditKinds.of(query.kind()).level());
        }
        if (query.action() != null) {
            entryFilter.append(" AND main.main_action = :action");
            params.addValue("action", query.action().name());
        }

        String searchColumn = search == null ? "NULL::text" : """
            lower(translate(concat_ws(' ', change.old_row ->> 'name', change.new_row ->> 'name',
                CASE WHEN change.table_name = 'tenant_membership' THEN (SELECT member.name FROM app_user member
                    WHERE member.id = (COALESCE(change.new_row, change.old_row) ->> 'user_id')::uuid) END),
                :accented, :plain))""";
        String sql = """
            WITH scoped AS (
                SELECT change.id, change.tx_id, change.changed_at, change.user_id, change.row_id, change.action,
                       change.old_row, change.new_row, change.scope_ids, %s AS level, %s AS search
                FROM audit_change change
                WHERE change.tenant_id = :tenant%s
            ),
            tx AS (
                SELECT tx_id, min(changed_at) AS at, (array_agg(user_id ORDER BY id))[1] AS user_id,
                       min(level) AS main_level
                FROM scoped
                GROUP BY tx_id
                HAVING true%s
            ),
            main_rows AS (
                SELECT scoped.tx_id, scoped.row_id, min(scoped.id) AS first_id,
                       CASE WHEN bool_or(scoped.action = 'INSERT') THEN 'CREATE'
                            WHEN bool_or(scoped.action = 'DELETE') THEN 'DELETE'
                            ELSE 'UPDATE' END AS main_action,
                       (array_agg(COALESCE(scoped.new_row, scoped.old_row) ORDER BY scoped.id DESC))[1] AS row_data
                FROM scoped
                JOIN tx ON tx.tx_id = scoped.tx_id AND scoped.level = tx.main_level
                GROUP BY scoped.tx_id, scoped.row_id
            ),
            main AS (
                SELECT DISTINCT ON (tx_id) tx_id, row_id, main_action, row_data,
                       count(*) OVER (PARTITION BY tx_id) AS item_count
                FROM main_rows
                ORDER BY tx_id, first_id
            )
            SELECT tx.tx_id, tx.at, tx.user_id, actor.name AS user_name, tx.main_level, main.row_id,
                   main.main_action, main.row_data::text AS row_data, main.item_count,
                   (SELECT member.name FROM app_user member
                    WHERE tx.main_level = :membershipLevel AND member.id = (main.row_data ->> 'user_id')::uuid)
                       AS member_name
            FROM tx
            JOIN main ON main.tx_id = tx.tx_id
            LEFT JOIN app_user actor ON actor.id = tx.user_id
            WHERE true%s
            ORDER BY tx.at DESC, tx.tx_id DESC
            LIMIT :limit OFFSET :offset
            """.formatted(AuditKinds.levelSql("change.table_name"), searchColumn, rowFilter, txFilter, entryFilter);
        params.addValue("membershipLevel", AuditKinds.MEMBERSHIP.level());

        List<AuditEntryResponse> entries = jdbc.query(sql, params, (rs, rowNum) -> entry(rs));
        boolean hasMore = entries.size() > query.size();
        return new AuditPageResponse(hasMore ? entries.subList(0, query.size()) : entries, hasMore);
    }

    public AuditDetailResponse get(UUID tenantId, String id) {
        long txId = parseId(id);
        List<DetailRow> rows = jdbc.query("""
            SELECT grouped.*, (SELECT member.name FROM app_user member
                               WHERE grouped.table_name = 'tenant_membership'
                                 AND member.id = (grouped.current_row ->> 'user_id')::uuid)
                                  AS member_name,
                   actor.name AS user_name
            FROM (
                SELECT change.table_name, change.row_id, min(change.id) AS first_id, min(change.changed_at) AS at,
                       (array_agg(change.user_id ORDER BY change.id))[1] AS user_id,
                       bool_or(change.action = 'INSERT') AS inserted, bool_or(change.action = 'DELETE') AS deleted,
                       (array_agg(change.old_row ORDER BY change.id))[1] AS before_row,
                       (array_agg(change.new_row ORDER BY change.id DESC))[1] AS after_row,
                       (array_agg(COALESCE(change.new_row, change.old_row) ORDER BY change.id DESC))[1] AS current_row
                FROM audit_change change
                WHERE change.tenant_id = :tenant AND change.tx_id = :txId
                GROUP BY change.table_name, change.row_id
            ) grouped
            LEFT JOIN app_user actor ON actor.id = grouped.user_id
            ORDER BY grouped.first_id
            """, new MapSqlParameterSource("tenant", tenantId).addValue("txId", txId), (rs, rowNum) -> new DetailRow(
            rs.getString("table_name"), rs.getObject("row_id", UUID.class),
            rs.getObject("at", OffsetDateTime.class).toInstant(), user(rs),
            action(rs.getBoolean("inserted"), rs.getBoolean("deleted")),
            parse(rs.getString("before_row")), parse(rs.getString("after_row")), parse(rs.getString("current_row")),
            rs.getString("member_name")));
        if (rows.isEmpty()) {
            throw ServiceErrors.notFound("Audit entry").get();
        }

        List<AuditItemResponse> items = rows.stream().map(AuditService::item).toList();
        DetailRow first = rows.get(0);
        return new AuditDetailResponse(id, first.at(), first.user(), items);
    }

    private AuditEntryResponse entry(ResultSet rs) throws SQLException {
        AuditKinds kind = AuditKinds.values()[rs.getInt("main_level") - 1];
        Map<String, Object> row = parse(rs.getString("row_data"));
        AuditMainItemResponse main = new AuditMainItemResponse(kind.kind, rs.getObject("row_id", UUID.class),
            kind.label(row, rs.getString("member_name")), AuditActionEnum.valueOf(rs.getString("main_action")));
        return new AuditEntryResponse(Long.toString(rs.getLong("tx_id")), rs.getObject("at", OffsetDateTime.class).toInstant(),
            user(rs), main, rs.getInt("item_count"));
    }

    private static AuditItemResponse item(DetailRow row) {
        AuditKinds kind = AuditKinds.ofTable(row.table());
        Map<String, Object> geometrySource = row.action() == AuditActionEnum.DELETE ? row.before() : row.after();
        return new AuditItemResponse(kind.kind, row.id(), kind.label(row.current(), row.memberName()), row.action(),
            kind.parentId(row.current()), visible(kind, row.before()), visible(kind, row.after()),
            geometry(geometrySource), geometryBefore(row));
    }

    private static AuditUserResponse user(ResultSet rs) throws SQLException {
        UUID userId = rs.getObject("user_id", UUID.class);
        return userId == null ? null : new AuditUserResponse(userId, rs.getString("user_name"));
    }

    /** Criada na ação vale como criação (mesmo se editada depois); senão, excluída; senão, edição. */
    private static AuditActionEnum action(boolean inserted, boolean deleted) {
        if (inserted) {
            return AuditActionEnum.CREATE;
        }
        return deleted ? AuditActionEnum.DELETE : AuditActionEnum.UPDATE;
    }

    private static long parseId(String id) {
        try {
            return Long.parseLong(id);
        } catch (NumberFormatException invalid) {
            throw ServiceErrors.notFound("Audit entry").get();
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parse(String row) {
        return row == null ? null : json.readValue(row, LinkedHashMap.class);
    }

    /** Linha como o recurso: chaves com o nome do campo da API (senão a coluna em camelCase), sem as escondidas. */
    private static Map<String, Object> visible(AuditKinds kind, Map<String, Object> row) {
        if (row == null) {
            return null;
        }
        Map<String, Object> visible = new LinkedHashMap<>();
        row.forEach((column, value) -> {
            if (!HIDDEN_COLUMNS.contains(column)) {
                String apiField = kind.apiField(column);
                visible.put(apiField != null ? apiField : camelCase(column), value);
            }
        });
        return visible;
    }

    @SuppressWarnings("unchecked")
    /** Posição de antes numa edição que moveu o item (ou mudou o traçado); nos outros casos, nulo. */
    private static Map<String, Object> geometryBefore(DetailRow row) {
        if (row.action() != AuditActionEnum.UPDATE) {
            return null;
        }
        Map<String, Object> before = geometry(row.before());
        return before == null || before.equals(geometry(row.after())) ? null : before;
    }

    private static Map<String, Object> geometry(Map<String, Object> row) {
        return row != null && row.get(GEOMETRY_COLUMN) instanceof Map<?, ?> geometry
            ? (Map<String, Object>) geometry : null;
    }

    private static String camelCase(String column) {
        Matcher matcher = SNAKE.matcher(column);
        StringBuilder camel = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(camel, matcher.group(1).toUpperCase(Locale.ROOT));
        }
        return matcher.appendTail(camel).toString();
    }

    /** Padrão LIKE do texto buscado: sem acento, minúsculo, curingas escapados; nulo se vazio. */
    private static String normalizedSearch(String q) {
        if (q == null || q.isBlank()) {
            return null;
        }
        String plain = stripAccents(q.strip()).toLowerCase(Locale.ROOT);
        return "%" + plain.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }

    private static String stripAccents(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
    }

    private record DetailRow(String table, UUID id, Instant at, AuditUserResponse user, AuditActionEnum action,
                             Map<String, Object> before, Map<String, Object> after,
                             /** Foto mais recente não nula da linha (existe mesmo se criada e excluída na ação). */
                             Map<String, Object> current, String memberName) {
    }
}
