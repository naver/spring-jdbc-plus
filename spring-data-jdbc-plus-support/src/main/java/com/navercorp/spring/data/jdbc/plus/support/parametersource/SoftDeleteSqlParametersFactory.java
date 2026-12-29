package com.navercorp.spring.data.jdbc.plus.support.parametersource;

import java.sql.JDBCType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.BiFunction;

import org.jspecify.annotations.Nullable;
import org.springframework.data.core.TypeInformation;
import org.springframework.data.jdbc.core.convert.JdbcConverter;
import org.springframework.data.jdbc.core.mapping.JdbcValue;
import org.springframework.data.jdbc.support.JdbcUtil;
import org.springframework.data.mapping.PersistentPropertyAccessor;
import org.springframework.data.relational.core.mapping.AggregatePath;
import org.springframework.data.relational.core.mapping.RelationalMappingContext;
import org.springframework.data.relational.core.mapping.RelationalPersistentEntity;
import org.springframework.data.relational.core.mapping.RelationalPersistentProperty;
import org.springframework.data.relational.core.sql.SqlIdentifier;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import com.navercorp.spring.data.jdbc.plus.support.convert.SoftDeleteProperty;
import com.navercorp.spring.data.jdbc.plus.support.convert.SqlGenerator;

/**
 * Creates the {@link SqlParameterSource} for soft delete SQL operations.
 *
 * @see org.springframework.data.jdbc.core.convert.SqlParametersFactory
 */
public class SoftDeleteSqlParametersFactory {

	private final RelationalMappingContext context;
	private final JdbcConverter converter;

	public SoftDeleteSqlParametersFactory(JdbcConverter converter) {
		this(converter.getMappingContext(),  converter);
	}

	public SoftDeleteSqlParametersFactory(
		RelationalMappingContext context,
		JdbcConverter converter
	) {
		this.context = context;
		this.converter = converter;
	}

	public <T> SqlParameterSource forSoftDeleteById(
		Object id,
		Class<T> domainType,
		SoftDeleteProperty softDeleteProperty
	) {
		return doWithIdentifiers(domainType, (columns, idProperty, complexId) -> {

			ParameterSourceHolder holder = new ParameterSourceHolder();
			BiFunction<Object, AggregatePath, Object> valueExtractor = getIdMapper(complexId);

			columns.forEach((ap, ci) -> holder.addValue(ci.name(), //
				ap.getRequiredLeafProperty(), valueExtractor.apply(id, ap)));

			addSoftDeletePropertyValue(softDeleteProperty, holder.getParameterSource());

			return holder.getParameterSource();
		});
	}

	public <T> SqlParameterSource forSoftDeleteByIdWithVersion(
		Object id,
		Class<T> domainType,
		SoftDeleteProperty softDeleteProperty,
		SqlIdentifier versionPropertyName,
		Number previousVersion
	) {
		return doWithIdentifiers(domainType, (columns, idProperty, complexId) -> {

			ParameterSourceHolder holder = new ParameterSourceHolder();
			BiFunction<Object, AggregatePath, Object> valueExtractor = getIdMapper(complexId);

			columns.forEach((ap, ci) -> holder.addValue(ci.name(), //
				ap.getRequiredLeafProperty(), valueExtractor.apply(id, ap)));

			holder.getParameterSource().addValue(versionPropertyName, previousVersion);
			addVersionToUpdatePropertyValue(domainType, previousVersion, holder);

			addSoftDeletePropertyValue(softDeleteProperty, holder.getParameterSource());

			return holder.getParameterSource();
		});
	}

	public <T> SqlParameterSource forSoftDeleteAll(SoftDeleteProperty softDeleteProperty) {
		SqlIdentifierParameterSource parameterSource = new SqlIdentifierParameterSource();

		addSoftDeletePropertyValue(softDeleteProperty, parameterSource);

		return parameterSource;
	}

	public <T> SqlParameterSource forSoftDeleteByIds(
		Iterable<?> ids,
		Class<T> domainType,
		SoftDeleteProperty softDeleteProperty
	) {

		return doWithIdentifiers(domainType, (columns, idProperty, complexId) -> {

			ParameterSourceHolder holder = new ParameterSourceHolder();
			BiFunction<Object, AggregatePath, Object> valueExtractor = getIdMapper(complexId);

			List<@Nullable Object> parameterValues = new ArrayList<>(ids instanceof Collection<?> c ? c.size() : 16);

			if (complexId == null || columns.size() == 1) {

				for (Object id : ids) {
					appendIdentifier(holder, columns, id, valueExtractor, parameterValues);
				}
			} else {
				for (Object id : ids) {

					List<@Nullable Object> tuple = new ArrayList<>(columns.size());
					appendIdentifier(holder, columns, id, valueExtractor, tuple);
					parameterValues.add(tuple.toArray(new Object[0]));
				}
			}

			holder.getParameterSource().addValue(SqlGenerator.IDS_SQL_PARAMETER, parameterValues);

			addSoftDeletePropertyValue(softDeleteProperty, holder.getParameterSource());

			return holder.getParameterSource();
		});
	}

	private static void appendIdentifier(
		ParameterSourceHolder holder,
		AggregatePath.ColumnInfos columns,
		Object id,
		BiFunction<Object, AggregatePath, Object> valueExtractor,
		List<@Nullable Object> tuple
	) {

		columns.forEach((ap, ci) -> {
			JdbcValue writeValue = holder.getWriteValue(ap.getRequiredLeafProperty(), valueExtractor.apply(id, ap));
			tuple.add(writeValue.getValue());
		});
	}

	/**
	 * COPY {@link org.springframework.data.jdbc.core.convert.SqlParametersFactory#getIdMapper}
	 */
	private BiFunction<Object, AggregatePath, @Nullable Object> getIdMapper(
		@Nullable RelationalPersistentEntity<?> complexId
	) {

		if (complexId == null) {
			return (id, aggregatePath) -> id;
		}

		return (id, aggregatePath) -> {

			PersistentPropertyAccessor<Object> accessor = complexId.getPropertyAccessor(id);
			return accessor.getProperty(aggregatePath.getRequiredLeafProperty());
		};
	}

	/**
	 * COPY {@link org.springframework.data.jdbc.core.convert.SqlParametersFactory#getRequiredPersistentEntity}
	 */
	@SuppressWarnings("unchecked")
	private <S> RelationalPersistentEntity<S> getRequiredPersistentEntity(Class<S> domainType) {
		return (RelationalPersistentEntity<S>)context.getRequiredPersistentEntity(domainType);
	}

	private <T> T doWithIdentifiers(Class<?> domainType, IdentifierCallback<T> callback) {

		RelationalPersistentEntity<?> entity = context.getRequiredPersistentEntity(domainType);
		RelationalPersistentProperty idProperty = entity.getRequiredIdProperty();
		RelationalPersistentEntity<?> complexId = context.getPersistentEntity(idProperty);
		AggregatePath.ColumnInfos columns = context.getAggregatePath(entity).getTableInfo().idColumnInfos();

		return callback.doWithIdentifiers(columns, idProperty, complexId);
	}

	interface IdentifierCallback<T> {

		T doWithIdentifiers(AggregatePath.ColumnInfos columns, RelationalPersistentProperty idProperty,
			@Nullable RelationalPersistentEntity<?> complexId);
	}

	private <S> void addVersionToUpdatePropertyValue(
		Class<S> domainType,
		Number previousVersion,
		ParameterSourceHolder holder
	) {
		RelationalPersistentEntity<S> persistentEntity = getRequiredPersistentEntity(domainType);

		persistentEntity.doWithAll(property -> {
			if (property.isVersionProperty()) {
				SqlIdentifier paramName = property.getColumnName();

				holder.addValue(paramName, property, previousVersion.longValue() + 1);
			}
		});
	}

	private void addSoftDeletePropertyValue(
		SoftDeleteProperty softDeleteProperty,
		SqlIdentifierParameterSource parameterSource
	) {
		Object updateValue = softDeleteProperty.getUpdateValue();

		if (updateValue instanceof Boolean) {
			boolean booleanValue = Boolean.TRUE.equals(updateValue);

			parameterSource.addValue(
				softDeleteProperty.getColumnName(),
				booleanValue ? 1 : 0,
				JDBCType.INTEGER.getVendorTypeNumber()
			);
		} else {
			parameterSource.addValue(
				softDeleteProperty.getColumnName(),
				converter.writeValue(updateValue, TypeInformation.of(updateValue.getClass())),
				JDBCType.VARCHAR.getVendorTypeNumber()
			);
		}
	}

	class ParameterSourceHolder {

		private final SqlIdentifierParameterSource parameterSource = new SqlIdentifierParameterSource();

		public void addValue(RelationalPersistentProperty property, @Nullable Object value) {
			addValue(property.getColumnName(), property, value);
		}

		public void addValue(SqlIdentifier paramName, RelationalPersistentProperty property, @Nullable Object value) {

			JdbcValue jdbcValue = getWriteValue(property, value);
			parameterSource.addValue(paramName, jdbcValue);
		}

		public void addValue(SqlIdentifier paramName, @Nullable Object value, Class<?> javaType) {

			JdbcValue jdbcValue = converter.writeJdbcValue(value, javaType, JdbcUtil.targetSqlTypeFor(javaType));
			parameterSource.addValue(paramName, jdbcValue);
		}

		JdbcValue getWriteValue(RelationalPersistentProperty property, @Nullable Object value) {
			return converter.writeJdbcValue(
				value,
				converter.getColumnType(property),
				converter.getTargetSqlType(property)
			);
		}

		public void addAll(ParameterSourceHolder others) {
			this.parameterSource.addAll(others.parameterSource);
		}

		public SqlIdentifierParameterSource getParameterSource() {
			return parameterSource;
		}

	}
}
