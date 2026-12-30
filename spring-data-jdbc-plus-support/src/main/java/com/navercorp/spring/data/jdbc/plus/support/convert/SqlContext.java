/*
 * Copyright 2019-present the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.navercorp.spring.data.jdbc.plus.support.convert;

import org.springframework.data.relational.core.mapping.AggregatePath;
import org.springframework.data.relational.core.mapping.AggregatePath.ColumnInfo;
import org.springframework.data.relational.core.mapping.RelationalPersistentEntity;
import org.springframework.data.relational.core.sql.Aliased;
import org.springframework.data.relational.core.sql.Column;
import org.springframework.data.relational.core.sql.SqlIdentifier;
import org.springframework.data.relational.core.sql.Table;

/**
 * Utility to get from path to SQL DSL elements.
 *
 * @author Jens Schauder
 * @author Mark Paluch
 * @author Tyler Van Gorder
 * @author Myeonghyeon Lee
 * @since 1.1

 * Copy org.springframework.data.jdbc.core.convert.SqlContext
 * Verified: 592f483699fda8ef5d6ba846162dffd54a922c94
 */
class SqlContext implements SqlContexts {

	private final RelationalPersistentEntity<?> entity;
	private final Table table;

	SqlContext(RelationalPersistentEntity<?> entity) {

		this.entity = entity;
		this.table = getEntityTable(entity);
	}

	private static Table getEntityTable(RelationalPersistentEntity<?> entity) {
		Table table = Table.create(entity.getQualifiedTableName());
		SqlIdentifier tableAlias = TableAliasUtils.getTableAlias(entity);
		if (tableAlias != null) {
			table = table.as(tableAlias);
		}
		return table;
	}

	@Override
	public Column getVersionColumn() {
		return table.column(entity.getRequiredVersionProperty().getColumnName());
	}

	@Override
	public Column getDmlVersionColumn() {
		Table dmlTable = table;
		if (table instanceof Aliased) {
			dmlTable = Table.create(table.getName());
		}
		return dmlTable.column(entity.getRequiredVersionProperty().getColumnName());
	}

	@Override
	public Table getTable() {
		return table;
	}

	@Override
	public Table getTable(AggregatePath path) {
		SqlIdentifier tableAlias = PropertyPathUtils.getTableAlias(path);
		Table table = Table.create(path.getTableInfo().qualifiedTableName());
		return tableAlias == null ? table : table.as(tableAlias);
	}

	private Table getDmlTable(AggregatePath path) {
		SqlIdentifier tableAlias = path.getTableInfo().tableAlias();
		Table table = Table.create(path.getTableInfo().qualifiedTableName());
		return tableAlias == null ? table : table.as(tableAlias);
	}

	@Override
	public Column getColumn(AggregatePath path) {
		SqlIdentifier columnName = path.getColumnInfo().name();
		SqlIdentifier columnAlias = PropertyPathUtils.getColumnAlias(path, columnName);
		return getAliasedColumn(path, path.getColumnInfo(), columnAlias);
	}

	@Override
	public Column getDmlColumn(AggregatePath path) {
		SqlIdentifier columnName = path.getColumnInfo().name();
		SqlIdentifier columnAlias = PropertyPathUtils.getColumnAlias(path, columnName);
		return getDmlTable(path).column(columnName).as(columnAlias);
	}

	@Override
	public Column getAnyReverseColumn(AggregatePath path) {
		AggregatePath.ColumnInfo columnInfo = path.getTableInfo().backReferenceColumnInfos().any();
		SqlIdentifier reverseColumnAlias = PropertyPathUtils.getReverseColumnAlias(path, columnInfo.name());
		return getAliasedColumn(path, columnInfo, reverseColumnAlias);
	}

	/**
	 * DIFF: additional 'columnAlias' argument
	 * for {@link com.navercorp.spring.jdbc.plus.commons.annotations.SqlTableAlias}
	 */
	private Column getAliasedColumn(AggregatePath path, ColumnInfo columnInfo, SqlIdentifier columnAlias) {
		return getTable(path).column(columnInfo.name()).as(columnAlias);
	}
}
