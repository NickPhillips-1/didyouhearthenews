package com.newsrater.ingest.schema;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.hibernate.boot.model.naming.Identifier;
import org.hibernate.boot.model.naming.PhysicalNamingStrategy;
import org.hibernate.boot.model.relational.Namespace;
import org.hibernate.boot.model.relational.Sequence;
import org.hibernate.engine.jdbc.env.spi.JdbcEnvironment;
import org.hibernate.mapping.Table;
import org.hibernate.tool.schema.spi.SchemaFilter;
import org.junit.jupiter.api.Test;

class IngestSchemaFilterProviderTest {

    @Test
    void createDropMigrateTruncateAndValidateIgnoreLeanAndIngest() {
        IngestSchemaFilterProvider provider = new IngestSchemaFilterProvider();
        Table lean = new Table();
        lean.setName("sample");
        lean.setSchema("LEAN");
        Table ingest = new Table();
        ingest.setName("fact_article");
        ingest.setSchema("ingest");
        Table cluster = new Table();
        cluster.setName("fact_feature");
        cluster.setSchema("CLUSTER");
        Table watch = new Table();
        watch.setName("clip");
        watch.setSchema("watch");
        Table office = new Table();
        office.setName("holder");
        office.setSchema("OFFICE");
        Table outlet = new Table();
        outlet.setName("dim_outlet");

        Sequence leanSequence = new Sequence(
                "orm", null, Identifier.toIdentifier("lean"), Identifier.toIdentifier("sample_seq"));
        Sequence publicSequence = new Sequence(
                "orm", null, null, Identifier.toIdentifier("outlet_seq"));

        Namespace leanNamespace = namespace("LeAn");
        Namespace publicNamespace = namespace(null);

        List<SchemaFilter> filters = List.of(
                provider.getCreateFilter(),
                provider.getDropFilter(),
                provider.getMigrateFilter(),
                provider.getTruncatorFilter(),
                provider.getValidateFilter());
        for (SchemaFilter filter : filters) {
            assertThat(filter.includeTable(lean)).isFalse();
            assertThat(filter.includeTable(ingest)).isFalse();
            assertThat(filter.includeTable(cluster)).isFalse();
            assertThat(filter.includeTable(watch)).isFalse();
            assertThat(filter.includeTable(office)).isFalse();
            assertThat(filter.includeTable(outlet)).isTrue();
            assertThat(filter.includeSequence(leanSequence)).isFalse();
            assertThat(filter.includeSequence(publicSequence)).isTrue();
            assertThat(filter.includeNamespace(leanNamespace)).isFalse();
            assertThat(filter.includeNamespace(publicNamespace)).isTrue();
        }
    }

    private static Namespace namespace(String schema) {
        Identifier schemaId = schema == null ? null : Identifier.toIdentifier(schema);
        return new Namespace(IDENTITY, null, new Namespace.Name(null, schemaId));
    }

    private static final PhysicalNamingStrategy IDENTITY = new PhysicalNamingStrategy() {
        @Override
        public Identifier toPhysicalCatalogName(Identifier name, JdbcEnvironment jdbcEnvironment) {
            return name;
        }

        @Override
        public Identifier toPhysicalSchemaName(Identifier name, JdbcEnvironment jdbcEnvironment) {
            return name;
        }

        @Override
        public Identifier toPhysicalTableName(Identifier name, JdbcEnvironment jdbcEnvironment) {
            return name;
        }

        @Override
        public Identifier toPhysicalSequenceName(Identifier name, JdbcEnvironment jdbcEnvironment) {
            return name;
        }

        @Override
        public Identifier toPhysicalColumnName(Identifier name, JdbcEnvironment jdbcEnvironment) {
            return name;
        }
    };
}
