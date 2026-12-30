/*
 * Spring JDBC Plus
 *
 * Copyright 2020-2025 NAVER Corp.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.navercorp.spring.data.jdbc.plus.support.parametersource;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.data.jdbc.core.mapping.JdbcValue;
import org.springframework.data.relational.core.sql.SqlIdentifier;
import org.springframework.jdbc.core.namedparam.AbstractSqlParameterSource;

/**
 * Implementation of the {@link org.springframework.jdbc.core.namedparam.SqlParameterSource} interface based on
 * {@link SqlIdentifier} instead of {@link String} for names.
 *
 * @author Jens Schauder
 * @author Myeonghyeon Lee
 * @since 2.0
 *
 * COPY: org.springframework.data.jdbc.core.convert.SqlIdentifierParameterSource
 */
class SqlIdentifierParameterSource
	extends AbstractSqlParameterSource
	implements MutableSqlIdentifierParameterSource {
	private final Set<SqlIdentifier> identifiers = new HashSet<>(16, 1f);
	private final Map<String, Object> namesToValues = new HashMap<>(16, 1f);

	public void addValue(SqlIdentifier paramName, JdbcValue jdbcValue) {
		addValue(paramName, jdbcValue.getValue(), jdbcValue.getJdbcType().getVendorTypeNumber());
	}

	@Override
	public boolean hasValue(String paramName) {
		return namesToValues.containsKey(paramName);
	}

	@Override
	public @Nullable Object getValue(String paramName) throws IllegalArgumentException {
		return namesToValues.get(paramName);
	}

	@Override
	public String[] getParameterNames() {
		return namesToValues.keySet().toArray(new String[0]);
	}

	@Override
	public Set<SqlIdentifier> getIdentifiers() {
		return Collections.unmodifiableSet(identifiers);
	}

	@Override
	public void addValue(SqlIdentifier name, Object value) {
		addValue(name, value, Integer.MIN_VALUE);
	}

	@Override
	public void addValue(SqlIdentifier identifier, @Nullable Object value, int sqlType) {

		identifiers.add(identifier);
		String name = BindParameterNameSanitizer.sanitize(identifier.getReference());
		namesToValues.put(name, value);
		registerSqlType(name, sqlType);
	}

	@Override
	public void addAll(MutableSqlIdentifierParameterSource others) {

		for (SqlIdentifier identifier : others.getIdentifiers()) {

			String name = BindParameterNameSanitizer.sanitize(identifier.getReference());;
			addValue(identifier, others.getValue(name), others.getSqlType(name));
		}
	}

	int size() {
		return namesToValues.size();
	}
}
