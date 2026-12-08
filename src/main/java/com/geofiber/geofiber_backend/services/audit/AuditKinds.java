package com.geofiber.geofiber_backend.services.audit;

import com.geofiber.geofiber_backend.enums.audit.AuditKindEnum;

import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Tabelas auditadas (V16) vistas pelo histórico: o tipo de cada uma, o nível (o item principal de uma
 * entrada é o de maior nível, isto é, o primeiro da ordem, presente), a coluna do pai e o rótulo de um item sem nome.
 * As linhas chegam como a foto do {@code audit_change}: chaves em snake_case.
 */
enum AuditKinds {
    // Ordem = nível: OLT, caixa, cabo, cliente, membro; depois porta PON, bandeja, splitter, porta de
    // atendimento, conexão, fusão, tubo, fibra, ligação do cabo, porta de splitter, ponta de fibra.
    OLT(AuditKindEnum.OLT, "network_olt", null, row -> text(row, "name")),
    BOX(AuditKindEnum.BOX, "network_box", null, row -> text(row, "name")),
    CABLE(AuditKindEnum.CABLE, "network_cable", null, row -> text(row, "name")),
    CUSTOMER(AuditKindEnum.CUSTOMER, "customer", null, row -> text(row, "name")),
    MEMBERSHIP(AuditKindEnum.MEMBERSHIP, "tenant_membership", null, row -> null),
    OLT_PORT(AuditKindEnum.OLT_PORT, "olt_port", "olt_id", AuditKinds::oltPortLabel),
    TRAY(AuditKindEnum.TRAY, "tray", "box_id", row -> "Bandeja " + text(row, "tray_number")),
    SPLITTER(AuditKindEnum.SPLITTER, "splitter", "box_id", AuditKinds::splitterLabel),
    SERVICE_PORT(AuditKindEnum.SERVICE_PORT, "service_port", "box_id", AuditKinds::servicePortLabel),
    CONNECTION(AuditKindEnum.CONNECTION, "optical_connection", "box_id", row -> "Conexão"),
    SPLICE(AuditKindEnum.SPLICE, "splice", "tray_id", row -> "Fusão " + text(row, "position_number")),
    TUBE(AuditKindEnum.TUBE, "loose_tube", "cable_id", row -> "Tubo " + text(row, "tube_number")),
    FIBER(AuditKindEnum.FIBER, "fiber", "tube_id", row -> "Fibra " + text(row, "absolute_number")),
    CABLE_ATTACHMENT(AuditKindEnum.CABLE_ATTACHMENT, "cable_attachment", "cable_id",
        row -> "Ligação " + text(row, "sequence_number")),
    SPLITTER_PORT(AuditKindEnum.SPLITTER_PORT, "splitter_port", "splitter_id", AuditKinds::splitterPortLabel),
    FIBER_END(AuditKindEnum.FIBER_END, "fiber_termination", "fiber_id", row -> "Ponta " + text(row, "end_code"));

    private static final Map<String, AuditKinds> BY_TABLE =
        Arrays.stream(values()).collect(Collectors.toMap(kind -> kind.table, Function.identity()));
    private static final Map<AuditKindEnum, AuditKinds> BY_KIND =
        Arrays.stream(values()).collect(Collectors.toMap(kind -> kind.kind, Function.identity()));

    /** Colunas com outro nome na API (campos sem equivalente na API ficam com o nome da coluna). */
    private static final Map<AuditKinds, Map<String, String>> API_FIELDS = Map.of(
        BOX, Map.of("box_type", "type"),
        CABLE, Map.of("cable_role", "role"),
        CONNECTION, Map.of("connection_type", "type"),
        SPLITTER_PORT, Map.of("port_direction", "direction",
            "fed_by_port_id", "linkedPortId", "feed_attenuation_db", "linkAttenuationDb"),
        FIBER_END, Map.of("end_code", "end"));

    final AuditKindEnum kind;
    final String table;
    private final String parentColumn;
    private final Function<Map<String, Object>, String> label;

    AuditKinds(AuditKindEnum kind, String table, String parentColumn, Function<Map<String, Object>, String> label) {
        this.kind = kind;
        this.table = table;
        this.parentColumn = parentColumn;
        this.label = label;
    }

    static AuditKinds ofTable(String table) {
        AuditKinds kind = BY_TABLE.get(table);
        if (kind == null) {
            throw new IllegalStateException("Unknown audited table: " + table);
        }
        return kind;
    }

    static AuditKinds of(AuditKindEnum kind) {
        return BY_KIND.get(kind);
    }

    /** Nível na escolha do item principal: número menor = mais importante (primeiro da ordem). */
    int level() {
        return ordinal() + 1;
    }

    /** {@code CASE table_name WHEN ... THEN nível END}: só constantes desta classe, nada do usuário. */
    static String levelSql(String tableColumn) {
        return Arrays.stream(values())
            .map(kind -> "WHEN '" + kind.table + "' THEN " + kind.level())
            .collect(Collectors.joining(" ", "CASE " + tableColumn + " ", " END"));
    }

    /** Nome do campo na API do recurso, quando difere da coluna em camelCase; senão, nulo. */
    String apiField(String column) {
        return API_FIELDS.getOrDefault(this, Map.of()).get(column);
    }

    UUID parentId(Map<String, Object> row) {
        String column = parentColumn;
        if (this == SPLICE && row.get(column) == null) {
            column = "box_id";
        }
        Object value = column == null ? null : row.get(column);
        return value == null ? null : UUID.fromString(value.toString());
    }

    /** Rótulo do item; o do membro (nome do usuário) vem de fora, porque está em {@code app_user}. */
    String label(Map<String, Object> row, String memberName) {
        if (this == MEMBERSHIP) {
            return memberName;
        }
        return label.apply(row);
    }

    private static String text(Map<String, Object> row, String key) {
        Object value = row.get(key);
        return value == null ? null : value.toString();
    }

    private static String oltPortLabel(Map<String, Object> row) {
        String slot = text(row, "slot_number");
        String port = text(row, "port_number");
        return "1".equals(slot) ? "PON " + port : "PON " + slot + "/" + port;
    }

    private static String splitterLabel(Map<String, Object> row) {
        String ratio = text(row, "ratio");
        return ratio == null ? "Splitter" : "Splitter " + ratio.replaceFirst("^RATIO_(\\d+)_(\\d+)$", "$1:$2");
    }

    private static String servicePortLabel(Map<String, Object> row) {
        String own = text(row, "label");
        return own != null && !own.isBlank() ? own : "Porta " + text(row, "port_number");
    }

    private static String splitterPortLabel(Map<String, Object> row) {
        return "INPUT".equals(text(row, "port_direction")) ? "Entrada" : "Saída " + text(row, "port_number");
    }
}
