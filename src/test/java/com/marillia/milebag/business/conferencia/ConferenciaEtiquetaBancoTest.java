package com.marillia.milebag.business.conferencia;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** V69 contra PostgreSQL real: isolamento entre empresas (RNF01) e as regras gravadas na tabela. */
@Testcontainers
class ConferenciaEtiquetaBancoTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    private static final String PAPEL = "milebag_app_conferencia";
    private static final UUID EMPRESA_A = UUID.randomUUID();
    private static final UUID EMPRESA_B = UUID.randomUUID();

    @BeforeAll
    static void migrar() throws Exception {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();
        try (Connection admin = admin(); Statement st = admin.createStatement()) {
            st.execute("CREATE ROLE " + PAPEL + " LOGIN PASSWORD '" + PAPEL + "'");
            st.execute("GRANT USAGE ON SCHEMA public TO " + PAPEL);
            st.execute("GRANT SELECT, INSERT ON conferencia_etiqueta TO " + PAPEL);
            inserir(st, EMPRESA_A, "'RETIRADA', gen_random_uuid(), NULL, 'CONFERE', NULL");
            inserir(st, EMPRESA_B, "'ENTREGA', NULL, gen_random_uuid(), 'DIVERGENTE', 'ETIQUETA_REENVIO'");
        }
    }

    @Test
    void cadaEmpresaSoVeAsSuasConferencias() throws Exception {
        try (Connection app = DriverManager.getConnection(postgres.getJdbcUrl(), PAPEL, PAPEL); Statement st = app.createStatement()) {
            st.execute("SET app.current_tenant = '" + EMPRESA_A + "'");
            try (ResultSet linhas = st.executeQuery("SELECT tenant_id FROM conferencia_etiqueta")) {
                assertThat(linhas.next()).isTrue();
                assertThat(linhas.getObject(1, UUID.class)).isEqualTo(EMPRESA_A);
                assertThat(linhas.next()).isFalse();
            }
        }
    }

    @Test
    void divergenteSemMotivoERecusada() throws Exception {
        try (Connection admin = admin(); Statement st = admin.createStatement()) {
            assertThatThrownBy(() -> inserir(st, EMPRESA_A, "'RETIRADA', gen_random_uuid(), NULL, 'DIVERGENTE', NULL"))
                    .isInstanceOf(SQLException.class).hasMessageContaining("ck_conferencia_motivo");
        }
    }

    @Test
    void retiradaPrecisaDaRetiradaENaoDoComprovante() throws Exception {
        try (Connection admin = admin(); Statement st = admin.createStatement()) {
            assertThatThrownBy(() -> inserir(st, EMPRESA_A, "'RETIRADA', NULL, gen_random_uuid(), 'CONFERE', NULL"))
                    .isInstanceOf(SQLException.class).hasMessageContaining("ck_conferencia_etapa");
        }
    }

    private static Connection admin() throws SQLException {
        return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    /** Sem as chaves estrangeiras (so nesta conexao): aqui interessam a RLS e as regras da propria tabela. */
    private static void inserir(Statement st, UUID empresa, String momentoEtapaResultadoMotivo) throws SQLException {
        st.execute("SET session_replication_role = replica");
        st.execute("""
                INSERT INTO conferencia_etiqueta (id, tenant_id, entrega_id, bdo_id, motorista_id, origem, data_hora, criado_em, atualizado_em,
                    momento, retirada_id, comprovante_id, resultado, motivo)
                VALUES (gen_random_uuid(), '%s', gen_random_uuid(), gen_random_uuid(), gen_random_uuid(), 'DIGITADO', now(), now(), now(), %s)
                """.formatted(empresa, momentoEtapaResultadoMotivo));
    }
}
