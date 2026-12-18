package com.geofiber.geofiber_backend.services.audit;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Desliga o histórico de alterações (gatilhos da V16) até o fim da transação atual. Para trabalho do
 * sistema que não é ação de ninguém: rede de exemplo e exclusão de demonstração, adoção de linhas antigas.
 */
@Component
public class AuditSwitch {
    private final JdbcTemplate jdbc;

    public AuditSwitch(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Precisa de uma transação aberta: fora dela, não haveria o que desligar. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void offForCurrentTransaction() {
        jdbc.queryForObject("select set_config('app.audit_off', 'on', true)", String.class);
    }
}
