package bf.fasogestion.it;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.metamodel.EntityType;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.hibernate.annotations.Immutable;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.persister.entity.AbstractEntityPersister;
import org.hibernate.persister.entity.EntityPersister;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Etape 4 : le modele JPA correspond au schema Flyway et aux droits du role applicatif.
 * (La correspondance des types et des colonnes est deja verifiee par ddl-auto=validate au demarrage.)
 */
class JpaMappingIT extends AbstractIT {

    /** Tables volontairement non mappees : numerotation reservee a fn_next_document_number. */
    private static final Set<String> NOT_MAPPED = Set.of("document_sequences", "flyway_schema_history");

    @Autowired EntityManagerFactory emf;

    private List<EntityPersister> persisters() {
        var sf = emf.unwrap(SessionFactoryImplementor.class);
        List<EntityPersister> list = new ArrayList<>();
        for (EntityType<?> e : emf.getMetamodel().getEntities()) {
            list.add(sf.getMappingMetamodel().getEntityDescriptor(e.getJavaType()));
        }
        return list;
    }

    private static String table(EntityPersister p) {
        return p.getMappedClass().getAnnotation(Table.class).name();
    }

    @Test
    void chaqueTableDuSchemaEstMappee() {
        Set<String> tables = new TreeSet<>(jdbc.sql("""
                SELECT table_name FROM information_schema.tables
                 WHERE table_schema = 'public' AND table_type = 'BASE TABLE'""").query(String.class).list());
        tables.removeAll(NOT_MAPPED);
        Set<String> mapped = new TreeSet<>();
        persisters().forEach(p -> mapped.add(table(p)));
        assertThat(mapped).isEqualTo(tables);
    }

    /**
     * Le garde-fou principal : Hibernate n'envoie jamais une colonne que fasogestion_api n'a pas le droit
     * d'ecrire. Sinon la base repondrait 42501 en production.
     */
    @Test
    void hibernateNEcritQueLesColonnesAutorisees() {
        List<String> violations = new ArrayList<>();
        for (EntityPersister p : persisters()) {
            var ap = (AbstractEntityPersister) p;
            String t = table(p);
            boolean[] ins = p.getPropertyInsertability();
            boolean[] upd = p.getPropertyUpdateability();
            boolean immutable = p.getMappedClass().isAnnotationPresent(Immutable.class);
            for (int i = 0; i < p.getPropertyNames().length; i++) {
                for (String col : ap.getPropertyColumnNames(i)) {
                    if (ins[i] && !privilege(t, col, "INSERT")) violations.add(t + "." + col + " INSERT");
                    if (upd[i] && !immutable && !privilege(t, col, "UPDATE")) violations.add(t + "." + col + " UPDATE");
                }
            }
            // identifiant : envoye a l'INSERT (sauf IDENTITY et tables en lecture seule) ; jamais modifie
            boolean readOnly = immutable && !Set.of("audit_logs", "product_price_history").contains(t);
            for (String col : readOnly ? new String[0] : ap.getIdentifierColumnNames()) {
                boolean identity = "audit_logs".equals(t);
                if (!identity && !privilege(t, col, "INSERT")) violations.add(t + "." + col + " INSERT (id)");
            }
        }
        assertThat(violations).isEmpty();
    }

    @Test
    void lesColonnesProtegeesDuContratNeSontJamaisEcrites() {
        Set<String> protectedCols = Set.of("status", "amount_paid", "validated_at", "validated_by", "cancelled_at",
                "cancelled_by", "cancellation_reason", "cost_unit_price_snapshot", "returned_quantity",
                "received_quantity", "unit_cost_snapshot");
        // tables ou la colonne status appartient a l'application (caisse, paiements, depenses, systeme)
        Set<String> statusOwnedByApp = Set.of("cash_sessions", "payments", "expenses", "subscriptions",
                "licenses", "backups");
        List<String> written = new ArrayList<>();
        for (EntityPersister p : persisters()) {
            var ap = (AbstractEntityPersister) p;
            String t = table(p);
            if (p.getMappedClass().isAnnotationPresent(Immutable.class)) continue;
            for (int i = 0; i < p.getPropertyNames().length; i++) {
                for (String col : ap.getPropertyColumnNames(i)) {
                    if (!protectedCols.contains(col)) continue;
                    if (col.equals("status") && statusOwnedByApp.contains(t)) continue;
                    if (p.getPropertyInsertability()[i] || p.getPropertyUpdateability()[i]) written.add(t + "." + col);
                }
            }
        }
        assertThat(written).isEmpty();
    }

    @Test
    void lesTablesDeStockEtLesReferentielsSontImmutables() {
        for (EntityPersister p : persisters()) {
            String t = table(p);
            if (Set.of("stock_balances", "stock_movements", "units", "permissions", "subscription_plans",
                    "audit_logs", "product_price_history").contains(t)) {
                assertThat(p.getMappedClass().isAnnotationPresent(Immutable.class)).as(t).isTrue();
                assertThat(p.isMutable()).as(t).isFalse();
            }
        }
    }

    /** Chaque enumeration Java contient exactement les valeurs du CHECK correspondant. */
    @Test
    void lesEnumerationsCorrespondentAuxContraintesCheck() throws Exception {
        Pattern values = Pattern.compile("'([A-Z_]+)'::character varying");
        int checked = 0;
        for (EntityPersister p : persisters()) {
            String t = table(p);
            for (Field f : p.getMappedClass().getDeclaredFields()) {
                Enumerated en = f.getAnnotation(Enumerated.class);
                if (en == null) continue;
                assertThat(en.value()).isEqualTo(EnumType.STRING);
                String col = f.getAnnotation(jakarta.persistence.Column.class).name();
                String def = jdbc.sql("""
                        SELECT string_agg(pg_get_constraintdef(c.oid), ' ') FROM pg_constraint c
                         WHERE c.conrelid = ?::regclass AND c.contype = 'c'
                           AND pg_get_constraintdef(c.oid) LIKE '%(' || ?::text || ')::text = ANY%'""")
                        .params(t, col).query(String.class).single();
                assertThat(def).as(t + "." + col).isNotNull();
                Set<String> db = new TreeSet<>();
                // seule la partie qui suit "(col)::text = ANY" concerne cette colonne
                String part = def.substring(def.indexOf("(" + col + ")::text = ANY"));
                // jusqu'a la fin du tableau ; deux ecritures possibles : celle de CREATE TABLE
                // (ARRAY['A'::character varying])::text[] et celle relue apres pg_dump/restauration
                // ARRAY[('A'::character varying)::text] (meme contrainte, affichage different)
                part = part.substring(0, part.indexOf(']'));
                Matcher m = values.matcher(part);
                while (m.find()) db.add(m.group(1));
                Set<String> java = new TreeSet<>();
                Arrays.stream(f.getType().getEnumConstants()).forEach(c -> java.add(((Enum<?>) c).name()));
                assertThat(java).as(t + "." + col).isEqualTo(db);
                checked++;
            }
        }
        assertThat(checked).isEqualTo(19);
    }

    private boolean privilege(String table, String column, String priv) {
        return jdbc.sql("SELECT has_column_privilege('fasogestion_api', ?, ?, ?)")
                .params("public." + table, column, priv).query(Boolean.class).single();
    }
}
