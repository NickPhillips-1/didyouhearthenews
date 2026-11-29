package com.newsrater.ingest.schema;

import org.hibernate.boot.model.naming.Identifier;
import org.hibernate.boot.model.relational.Namespace;
import org.hibernate.boot.model.relational.Sequence;
import org.hibernate.mapping.Table;
import org.hibernate.tool.schema.spi.SchemaFilter;
import org.hibernate.tool.schema.spi.SchemaFilterProvider;

/**
 * Flyway owns schema {@code ingest}. Hibernate validate, create, drop, migrate,
 * and truncate stay on PUBLIC so unmapped ops tables are not part of ddl-auto.
 */
public class IngestSchemaFilterProvider implements SchemaFilterProvider {

    private static final SchemaFilter FILTER = new SchemaFilter() {
        @Override
        public boolean includeNamespace(Namespace namespace) {
            return !ingest(namespace.getName().getSchema());
        }

        @Override
        public boolean includeTable(Table table) {
            Identifier schema = table.getQualifiedTableName().getSchemaName();
            if (ingest(schema)) {
                return false;
            }
            String declared = table.getSchema();
            return declared == null || !declared.equalsIgnoreCase("ingest");
        }

        @Override
        public boolean includeSequence(Sequence sequence) {
            Identifier schema = sequence.getName().getSchemaName();
            return !ingest(schema);
        }
    };

    public IngestSchemaFilterProvider() {
    }

    @Override
    public SchemaFilter getCreateFilter() {
        return FILTER;
    }

    @Override
    public SchemaFilter getDropFilter() {
        return FILTER;
    }

    @Override
    public SchemaFilter getTruncatorFilter() {
        return FILTER;
    }

    @Override
    public SchemaFilter getMigrateFilter() {
        return FILTER;
    }

    @Override
    public SchemaFilter getValidateFilter() {
        return FILTER;
    }

    private static boolean ingest(Identifier schema) {
        return schema != null && "ingest".equalsIgnoreCase(schema.getText());
    }
}
