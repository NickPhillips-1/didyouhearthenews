package com.newsrater.ingest.schema;

import org.hibernate.boot.model.naming.Identifier;
import org.hibernate.boot.model.relational.Namespace;
import org.hibernate.boot.model.relational.QualifiedTableName;
import org.hibernate.boot.model.relational.Sequence;
import org.hibernate.mapping.Table;
import org.hibernate.tool.schema.spi.SchemaFilter;
import org.hibernate.tool.schema.spi.SchemaFilterProvider;

/**
 * Flyway owns schemas {@code ingest}, {@code lean}, {@code cluster}, {@code watch}, and {@code office}.
 * Hibernate validate, create, drop, migrate, and truncate stay on PUBLIC so those unmapped tables are not part of ddl-auto.
 * H2 folds unquoted schema names to upper case, so the comparison is case-insensitive.
 */
public class IngestSchemaFilterProvider implements SchemaFilterProvider {

    private static final SchemaFilter FILTER = new SchemaFilter() {
        @Override
        public boolean includeNamespace(Namespace namespace) {
            return !ignored(namespace.getName().getSchema());
        }

        @Override
        public boolean includeTable(Table table) {
            QualifiedTableName qualified = table.getQualifiedTableName();
            if (qualified != null && ignored(qualified.getSchemaName())) {
                return false;
            }
            return !ignoredName(table.getSchema());
        }

        @Override
        public boolean includeSequence(Sequence sequence) {
            return !ignored(sequence.getName().getSchemaName());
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

    private static boolean ignored(Identifier schema) {
        return schema != null && ignoredName(schema.getText());
    }

    private static boolean ignoredName(String schema) {
        return schema != null
                && ("ingest".equalsIgnoreCase(schema)
                || "lean".equalsIgnoreCase(schema)
                || "cluster".equalsIgnoreCase(schema)
                || "watch".equalsIgnoreCase(schema)
                || "office".equalsIgnoreCase(schema));
    }
}
