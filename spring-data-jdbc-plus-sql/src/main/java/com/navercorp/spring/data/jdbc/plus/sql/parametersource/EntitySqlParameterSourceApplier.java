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

package com.navercorp.spring.data.jdbc.plus.sql.parametersource;

import java.sql.SQLType;

import org.jspecify.annotations.Nullable;
import org.springframework.data.jdbc.core.convert.JdbcConverter;
import org.springframework.data.jdbc.core.mapping.AggregateReference;
import org.springframework.data.jdbc.core.mapping.JdbcValue;
import org.springframework.data.mapping.PersistentProperty;
import org.springframework.data.mapping.PersistentPropertyAccessor;
import org.springframework.data.relational.core.mapping.RelationalMappingContext;
import org.springframework.data.relational.core.mapping.RelationalPersistentEntity;
import org.springframework.data.relational.core.mapping.RelationalPersistentProperty;
import org.springframework.data.relational.core.sql.SqlIdentifier;

import com.navercorp.spring.data.jdbc.plus.support.convert.Association;
import com.navercorp.spring.data.jdbc.plus.support.parametersource.MutableSqlIdentifierParameterSource;

/**
 * The type Entity sql parameter source applier.
 *
 * @author Myeonghyeon Lee
 */
class EntitySqlParameterSourceApplier {
	private final RelationalMappingContext mappingContext;
	private final JdbcConverter jdbcConverter;

	/**
	 * Instantiates a new Entity sql parameter source applier.
	 *
	 * @param mappingContext the mapping context
	 * @param jdbcConverter  the jdbc converter
	 */
	EntitySqlParameterSourceApplier(RelationalMappingContext mappingContext, JdbcConverter jdbcConverter) {
		this.mappingContext = mappingContext;
		this.jdbcConverter = jdbcConverter;
	}

	/**
	 * Add parameter source.
	 *
	 * @param parameterSource  the parameter source
	 * @param instance         the instance
	 * @param persistentEntity the persistent entity
	 * @param prefix           the prefix
	 */
	// DefaultDataAccessStrategy#getParameterSource
	void addParameterSource(
		MutableSqlIdentifierParameterSource parameterSource,
		@Nullable Object instance,
		RelationalPersistentEntity<?> persistentEntity,
		String prefix
	) {
		PersistentPropertyAccessor<?> propertyAccessor = instance != null
			? persistentEntity.getPropertyAccessor(instance)
			: NoValuePropertyAccessor.instance();

		persistentEntity.doWithAll(property -> {
			if (!property.isWritable()) {
				return;
			}

			if (property.isEntity() && !property.isEmbedded()) {
				return;
			}

			if (Association.isAssociation(property)) {

				Association association = Association.from(property, this.jdbcConverter);
				if (association.isComplexIdentifier()) {

					Object value = propertyAccessor.getProperty(property);
					if (value instanceof AggregateReference<?, ?> ar) {
						value = ar.getId();
					}

					this.addParameterSource(parameterSource, value, association.getRequiredTargetIdentifierEntity(),
						prefix + property.getEmbeddedPrefix());
					return;
				}
			}

			if (property.isEmbedded()) {
				Object value = propertyAccessor.getProperty(property);
				RelationalPersistentEntity<?> embeddedEntity =
					this.mappingContext.getRequiredPersistentEntity(property.getTypeInformation());
				this.addParameterSource(
					parameterSource, value, embeddedEntity, prefix + property.getEmbeddedPrefix());
			} else {
				Object value = propertyAccessor.getProperty(property);
				SqlIdentifier paramName = property.getColumnName().transform(prefix::concat);
				this.addConvertedPropertyValue(parameterSource, property, value, paramName);
			}
		});
	}

	// DefaultDataAccessStrategy#addConvertedPropertyValue
	private void addConvertedPropertyValue(
		MutableSqlIdentifierParameterSource parameterSource,
		RelationalPersistentProperty property,
		@Nullable Object value,
		SqlIdentifier name
	) {
		Class<?> javaType = this.jdbcConverter.getColumnType(property);
		SQLType sqlType = this.jdbcConverter.getTargetSqlType(property);
		JdbcValue jdbcValue = this.jdbcConverter.writeJdbcValue(value, javaType, sqlType);
		parameterSource.addValue(name, jdbcValue.getValue(), jdbcValue.getJdbcType().getVendorTypeNumber());
	}

	/**
	 * COPY OF {@link org.springframework.data.jdbc.core.convert.SqlParametersFactory.NoValuePropertyAccessor}
	 * A {@link PersistentPropertyAccessor} implementation always returning null
	 *
	 * @param <T>
	 */
	@SuppressWarnings("unchecked")
	private static class NoValuePropertyAccessor<T> implements PersistentPropertyAccessor<T> {

		private static final NoValuePropertyAccessor<?> INSTANCE = new NoValuePropertyAccessor<>();

		/**
		 * Instance no value property accessor.
		 *
		 * @param <T> the type parameter
		 * @return the no value property accessor
		 */
		static <T> NoValuePropertyAccessor<T> instance() {
			return (NoValuePropertyAccessor<T>) INSTANCE;
		}

		@Override
		public void setProperty(PersistentProperty<?> property, @Nullable Object value) {
			throw new UnsupportedOperationException("Cannot set value on 'null' target object.");
		}

		@Override
		public @Nullable Object getProperty(PersistentProperty<?> property) {
			return null;
		}

		@Override
		public T getBean() {
			throw new UnsupportedOperationException("Cannot get bean of NoValuePropertyAccessor");
		}
	}
}
