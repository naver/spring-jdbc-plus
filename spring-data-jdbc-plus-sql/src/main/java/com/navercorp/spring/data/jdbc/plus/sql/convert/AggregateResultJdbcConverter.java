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

package com.navercorp.spring.data.jdbc.plus.sql.convert;

import static java.util.stream.Collectors.toList;
import static java.util.stream.Collectors.toMap;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.data.convert.CustomConversions;
import org.springframework.data.jdbc.core.convert.Identifier;
import org.springframework.data.jdbc.core.convert.JdbcTypeFactory;
import org.springframework.data.jdbc.core.convert.MappingJdbcConverter;
import org.springframework.data.jdbc.core.convert.RelationResolver;
import org.springframework.data.jdbc.core.mapping.AggregateReference;
import org.springframework.data.mapping.InstanceCreatorMetadata;
import org.springframework.data.mapping.MappingException;
import org.springframework.data.mapping.Parameter;
import org.springframework.data.mapping.PersistentProperty;
import org.springframework.data.mapping.PersistentPropertyAccessor;
import org.springframework.data.mapping.PersistentPropertyPath;
import org.springframework.data.mapping.model.CachingValueExpressionEvaluatorFactory;
import org.springframework.data.mapping.model.ParameterValueProvider;
import org.springframework.data.mapping.model.SpELContext;
import org.springframework.data.mapping.model.ValueExpressionEvaluator;
import org.springframework.data.mapping.model.ValueExpressionParameterValueProvider;
import org.springframework.data.relational.core.conversion.MappingRelationalConverter;
import org.springframework.data.relational.core.conversion.RowDocumentAccessor;
import org.springframework.data.relational.core.mapping.AggregatePath;
import org.springframework.data.relational.core.mapping.RelationalMappingContext;
import org.springframework.data.relational.core.mapping.RelationalPersistentEntity;
import org.springframework.data.relational.core.mapping.RelationalPersistentProperty;
import org.springframework.data.relational.domain.RowDocument;
import org.springframework.data.util.Streamable;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.jdbc.support.JdbcUtils;
import org.springframework.util.Assert;
import org.springframework.util.CollectionUtils;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.ObjectUtils;

import com.navercorp.spring.data.jdbc.plus.support.convert.Association;
import com.navercorp.spring.data.jdbc.plus.support.convert.PropertyPathUtils;

/**
 * The type Aggregate result jdbc converter.
 *
 * @author Myeonghyeon Lee
 */
public class AggregateResultJdbcConverter extends MappingJdbcConverter {
	private static final Logger LOG = LoggerFactory.getLogger(AggregateResultJdbcConverter.class);

	/**
	 * {@link org.springframework.data.jdbc.core.convert.RowDocumentResultSetExtractor#DUPLICATE_COLUMN_WARNING}
	 */
	private static final String DUPLICATE_COLUMN_WARNING =
		"ResultSet contains column \"{}\" multiple times. Later column index is {}";

	private SpELContext spElContext;

	private final ExpressionParser expressionParser = new SpelExpressionParser();

	private final CachingValueExpressionEvaluatorFactory valueExpressionEvaluatorFactory =
		new CachingValueExpressionEvaluatorFactory(expressionParser, this, o -> spElContext.getEvaluationContext(o));

	/**
	 * Instantiates a new Aggregate result jdbc converter.
	 *
	 * @param context          the context
	 * @param relationResolver the relation resolver
	 */
	public AggregateResultJdbcConverter(
		RelationalMappingContext context,
		RelationResolver relationResolver
	) {
		super(context, relationResolver);
		this.spElContext = new SpELContext(ResultMapPropertyAccessor.INSTANCE);
	}

	/**
	 * Instantiates a new Aggregate result jdbc converter.
	 *
	 * @param context              the context
	 * @param relationResolver     the relation resolver
	 * @param conversions          the conversions
	 * @param typeFactory          the type factory
	 */
	public AggregateResultJdbcConverter(
		RelationalMappingContext context,
		RelationResolver relationResolver,
		CustomConversions conversions,
		JdbcTypeFactory typeFactory
	) {
		super(context, relationResolver, conversions, typeFactory);
		this.spElContext = new SpELContext(ResultMapPropertyAccessor.INSTANCE);
	}

	@Override
	public void setApplicationContext(ApplicationContext applicationContext) {
		super.setApplicationContext(applicationContext);
		this.spElContext = new SpELContext(this.spElContext, applicationContext);
	}

	/**
	 * Map aggregate list.
	 *
	 * @param <T>       the type parameter
	 * @param entity    the entity
	 * @param resultSet the result set
	 * @return the list
	 */
	public final <T> List<T> mapAggregate(RelationalPersistentEntity<T> entity, ResultSet resultSet) {
		try {
			EntityPathRelations entityPathRelations = this.getEntityPathRelations(entity);
			List<Map<String, Object>> aggregateMapList = this.extractData(resultSet, entityPathRelations);

			List<T> result = new ArrayList<>();
			for (Map<String, Object> aggregateMap : aggregateMapList) {
				T aggregate = this.mapAggregate(entity, aggregateMap);
				result.add(aggregate);
			}

			return result;
		} catch (Exception e) {
			throw new MappingException("Result aggregate failure. entity: " + entity.getType(), e);
		}
	}

	/**
	 * Single Table {@link RowDocument} to Map
	 *
	 * @param entity    the entity
	 * @param rowDocument the {@link RowDocument}
	 * @return the map
	 */
	protected Map<String, Object> mapSingleTableRow(RelationalPersistentEntity<?> entity, RowDocument rowDocument) {
		return new SingleTableMapReadingContext(
			getMappingContext().getAggregatePath(entity),
			rowDocument,
			Identifier.empty(),
			null
		).mapRow();
	}

	/**
	 * Single Table {@link RowDocument} to Map
	 *
	 * @param path        the path
	 * @param rowDocument the row document
	 * @param identifier  the identifier
	 * @return the map
	 */
	protected Map<String, Object> mapSingleTableRow(
		AggregatePath path,
		RowDocument rowDocument,
		Identifier identifier
	) {
		return new SingleTableMapReadingContext(
			path.getLeafEntity(),
			rowDocument,
			path.getParentPath(),
			path,
			identifier,
			null
		).mapRow();
	}

	/**
	 * Single Table {@link RowDocument} to Key, Map(Value)
	 *
	 * @param path        the path
	 * @param rowDocument the row document
	 * @param identifier  the identifier
	 * @param key         the key
	 * @return the map    entry
	 */
	protected Map.Entry<Object, Map<String, Object>> mapSingleTableMapRow(
		AggregatePath path,
		RowDocument rowDocument,
		Identifier identifier,
		Object key
	) {
		Map<String, Object> mapValue = new SingleTableMapReadingContext(
			path.getLeafEntity(),
			rowDocument,
			path.getParentPath(),
			path,
			identifier,
			key
		).mapRow();

		return new HashMap.SimpleEntry<>(key, mapValue);
	}

	/**
	 * Map aggregate t.
	 *
	 * @param <T>          the type parameter
	 * @param entity       the entity
	 * @param aggregateMap the aggregate map
	 * @return the t
	 */
	@SuppressWarnings("unchecked")
	protected <T> T mapAggregate(
		RelationalPersistentEntity<T> entity,
		Map<String, Object> aggregateMap
	) {
		return (T)new MapReadingContext<>(
			getMappingContext().getAggregatePath(entity),
			aggregateMap
		).mapRow();
	}

	private List<Map<String, Object>> extractData(
		ResultSet resultSet,
		EntityPathRelations entityPathRelations
	) throws SQLException {

		AggregatePath rootPath = entityPathRelations.getRootPath();
		RelationalPersistentEntity<?> persistentEntity = rootPath.getLeafEntity();

		Assert.state(persistentEntity != null, "persistentEntity must not be null");

		Map<Object, ExtractedRow> extractedRows = new LinkedHashMap<>();

		while (resultSet.next()) {
			RowDocument document = toRowDocument(resultSet);
			Map<String, Object> entityMap = this.mapSingleTableRow(persistentEntity, document);

			Object rootId = this.getRootId(document, rootPath);
			ExtractedRow rootRow = extractedRows.computeIfAbsent(rootId, i -> new ExtractedRow(
				null, persistentEntity, entityMap, i, null, new LinkedMultiValueMap<>()));
			this.appendExtractRelationRows(document, rootRow, entityPathRelations.getRelations());
		}

		List<Map<String, Object>> result = new ArrayList<>(extractedRows.size());
		for (Map.Entry<Object, ExtractedRow> row : extractedRows.entrySet()) {
			ExtractedRow extractedRow = row.getValue();
			MultiValueMap<AggregatePath, RelationValue> relations =
				this.accumulateRelations(extractedRow.getRelations());
			this.setEntityRelations(
				extractedRow.getRoot(), extractedRow.getRootEntity(), relations);
			result.add(extractedRow.getRoot());
		}

		return result;
	}

	/**
	 * {@link org.springframework.data.jdbc.core.convert.RowDocumentResultSetExtractor#toRowDocument(ResultSet)}
	 */
	private RowDocument toRowDocument(ResultSet resultSet) throws SQLException {

		ResultSetMetaData md = resultSet.getMetaData();
		int columnCount = md.getColumnCount();
		RowDocument document = new RowDocument(columnCount);

		for (int i = 0; i < columnCount; i++) {

			Object rsv = JdbcUtils.getResultSetValue(resultSet, i + 1);
			String columnName = JdbcUtils.lookupColumnName(md, i + 1);
			Object old = document.putIfAbsent(columnName, rsv instanceof Array a ? a.getArray() : rsv);
			if (old != null) {
				LOG.warn(DUPLICATE_COLUMN_WARNING, columnName, i);
			}
		}

		return document;
	}

	private void appendExtractRelationRows(
		RowDocument rowDocument,
		ExtractedRow rootRow,
		Map<AggregatePath, EntityPathRelations> relationEntityPaths
	) throws SQLException {

		MultiValueMap<AggregatePath, ExtractedRow> relationEntities = rootRow.getRelations();

		for (Map.Entry<AggregatePath, EntityPathRelations> relationEntityPath
			: relationEntityPaths.entrySet()) {

			AggregatePath relationPath = relationEntityPath.getKey();
			RelationalPersistentProperty idProperty = relationPath.getRequiredIdProperty();
			List<ExtractedRow> relationRows = relationEntities.get(relationPath);

			Identifier identifier = this.getRelationEntityIdentifier(
				relationPath, Objects.requireNonNull(rootRow.getRootEntity()), rootRow.getRoot());

			if (identifier == null) {
				continue;
			}

			ExtractedRow extractedRow = this.extractRelationRow(
				rowDocument,
				rootRow.getRootId(),
				relationPath,
				identifier,
				relationEntityPath.getValue().getRelations());

			if (!extractedRow.hasValue(idProperty)) {
				continue;
			}

			if (CollectionUtils.isEmpty(relationRows)) {
				// First relation extract
				List<ExtractedRow> newRelations = new ArrayList<>();
				newRelations.add(extractedRow);

				relationEntities.put(relationPath, newRelations);
				continue;
			}

			ExtractedRow existRow = null;
			for (ExtractedRow relationRow : relationRows) {
				if (relationRow.getRootId().equals(extractedRow.getPropertyValue(idProperty))) {
					// Next row relation is same entity
					existRow = relationRow;
					break;
				}
			}

			if (existRow != null) {
				// extract relation rows
				this.appendExtractRelationRows(
					rowDocument,
					existRow,
					relationEntityPath.getValue().getRelations());
			} else {
				// extract new relation rows
				relationEntities.add(relationPath, extractedRow);
			}
		}
	}

	private ExtractedRow extractRelationRow(
		RowDocument rowDocument,
		@Nullable Object rootId,
		AggregatePath relationPath,
		Identifier identifier,
		Map<AggregatePath, EntityPathRelations> nestedRelations
	) throws SQLException {
		return extractRelationRow(rowDocument, rootId, relationPath, identifier, null, nestedRelations);
	}

	private ExtractedRow extractRelationRow(
		RowDocument rowDocument,
		@Nullable Object rootId,
		AggregatePath relationPath,
		Identifier identifier,
		@Nullable Object relationEntityId,
		Map<AggregatePath, EntityPathRelations> nestedRelations
	) throws SQLException {

		Map<String, Object> relationValue;
		Object key = null;
		if (relationPath.isMap()) {
			String keyColumn = this.getQualifierColumnAlias(relationPath);
			key = rowDocument.get(keyColumn);
			Map.Entry<Object, Map<String, Object>> relationMapEntry = this.mapSingleTableMapRow(
				relationPath, rowDocument, identifier, key);
			relationValue = relationMapEntry.getValue();
		} else {
			relationValue = this.mapSingleTableRow(
				relationPath, rowDocument, identifier);
		}

		if (relationEntityId == null) {
			relationEntityId = relationValue.get(relationPath.getRequiredIdProperty().getName());
		}

		ExtractedRow extractedRow = new ExtractedRow(
			rootId,
			relationPath.getLeafEntity(),
			relationValue,
			relationEntityId,
			key,
			new LinkedMultiValueMap<>());
		this.appendExtractRelationRows(rowDocument, extractedRow, nestedRelations);
		return extractedRow;
	}

	private EntityPathRelations getEntityPathRelations(RelationalPersistentEntity<?> entity) {
		AggregatePath rootPath = this.getMappingContext().getAggregatePath(entity);
		return this.getEntityPathRelations(rootPath);
	}

	private EntityPathRelations getEntityPathRelations(AggregatePath entityPath) {
		Map<AggregatePath, EntityPathRelations> relations = new HashMap<>();
		RelationalPersistentEntity<?> leafEntity = entityPath.getLeafEntity();

		Assert.state(leafEntity != null, "leafEntity must not be null");

		for (RelationalPersistentProperty property : leafEntity) {
			if (property.isEmbedded()) {
				continue;
			}

			if (property.isEntity() || (property.isCollectionLike() && property.isEntity()) || property.isMap()) {
				PersistentPropertyPath<? extends RelationalPersistentProperty> propertyPath =
					entityPath.append(property).getRequiredPersistentPropertyPath();
				AggregatePath relationPath = this.getMappingContext().getAggregatePath(propertyPath);
				EntityPathRelations entityPathRelations = this.getEntityPathRelations(relationPath);
				relations.put(relationPath, entityPathRelations);
			}
		}

		return new EntityPathRelations(entityPath, relations);
	}

	private MultiValueMap<AggregatePath, RelationValue> accumulateRelations(
		MultiValueMap<AggregatePath, ExtractedRow> extractedRows
	) {
		MultiValueMap<AggregatePath, RelationValue> relations = new LinkedMultiValueMap<>();
		for (Map.Entry<AggregatePath, List<ExtractedRow>> extractedRow : extractedRows.entrySet()) {

			AggregatePath path = extractedRow.getKey();
			List<ExtractedRow> rowValues = extractedRow.getValue();
			for (ExtractedRow rowValue : rowValues) {
				relations.add(path, RelationValue.from(rowValue));
				relations.addAll(this.accumulateRelations(rowValue.getRelations()));
			}
		}
		return relations;
	}

	private void setEntityRelations(
		Map<String, Object> rootEntity,
		@Nullable RelationalPersistentEntity<?> persistentEntity,
		MultiValueMap<AggregatePath, RelationValue> relationValues
	) {
		Assert.notNull(persistentEntity, "The persistentEntity must not be null.");

		for (Map.Entry<AggregatePath, List<RelationValue>> relations : relationValues.entrySet()) {

			AggregatePath propertyPath = relations.getKey();
			RelationalPersistentProperty property =
				propertyPath.getRequiredPersistentPropertyPath().getLeafProperty();

			// Set relations for root entity
			if (persistentEntity.getType() == property.getOwner().getType()) {
				rootEntity.put(property.getName(), this.determineRelationValue(property, relations.getValue()));
			} else {
				Map<Object, RelationValue> parentValues = relationValues.getOrDefault(
						propertyPath.getParentPath(),
						new ArrayList<>()
					).stream()
					.collect(toMap(RelationValue::getValueId, it -> it));

				MultiValueMap<Object, RelationValue> parentKeyChildren = new LinkedMultiValueMap<>();
				for (RelationValue value : relations.getValue()) {
					if (value.getParentId() == null) {
						continue;
					}
					parentKeyChildren.add(value.getParentId(), value);
				}

				for (Map.Entry<Object, List<RelationValue>> parentKeyChild : parentKeyChildren.entrySet()) {

					Map<String, Object> parentValue = parentValues.get(parentKeyChild.getKey()).getValue();
					List<RelationValue> relationValue = parentKeyChild.getValue();
					parentValue.put(property.getName(), this.determineRelationValue(property, relationValue));
				}
			}
		}
	}

	private Object getRootId(RowDocument rowDocument, AggregatePath rootPath) {
		if (rootPath.getRequiredIdProperty().isEmbedded()) {
			return read(rootPath.getRequiredIdProperty().getTypeInformation(),  rowDocument);
		}
		return rowDocument.get(rootPath.getRequiredIdProperty().getColumnName().getReference());
	}

	private @Nullable Identifier getRelationEntityIdentifier(
		AggregatePath relationPath,
		RelationalPersistentEntity<?> entity,
		Map<String, Object> entityMap
	) {
		Object id = entityMap.get(entity.getRequiredIdProperty().getName());
		if (id == null) {
			return null;
		}

		return Identifier.of(
			relationPath.getTableInfo().backReferenceColumnInfos().any().name(),
			id,
			Object.class
		);
	}

	protected String getQualifierColumnAlias(AggregatePath relationPath) {
		return Objects.requireNonNull(PropertyPathUtils.getTableAlias(relationPath)).getReference()
			+ "_" + Objects.requireNonNull(relationPath.getTableInfo().qualifierColumnInfo()).name().getReference();
	}

	private Object determineRelationValue(
		RelationalPersistentProperty property,
		List<RelationValue> relationValue
	) {
		if (property.isMap()) {
			return relationValue.stream()
				.distinct()
				.collect(toMap(RelationValue::getKeyValue, RelationValue::getValue));
		}

		List<Map<String, Object>> relationMapValues = relationValue.stream()
			.map(RelationValue::getValue)
			.distinct()
			.collect(toList());

		if (!property.isCollectionLike() && (property.isEntity() || property.isEmbedded())) {
			if (relationMapValues.size() > 1) {
				throw new MappingException(String.format(
					"Could not mapping path %s from value %s. "
						+ "property is entity but multiple value.",
					property.getOwner().getType() + "#" + property.getName(), relationMapValues));
			}

			if (!relationMapValues.isEmpty()) {
				return relationMapValues.get(0);
			}
		}

		return relationMapValues;
	}

	private boolean isSimpleProperty(RelationalPersistentProperty property) {
		return !property.isCollectionLike()
			&& !property.isEntity()
			&& !property.isMap()
			&& !property.isEmbedded();
	}

	private @Nullable RelationalPersistentEntity<?> getComplexIdentifierEntity(RelationalPersistentProperty property) {
		Association association = Association.detect(property, this);
		if (association == null || !association.isComplexIdentifier()) {
			return null;
		}

		return association.getRequiredTargetIdentifierEntity();
	}

	/**
	 * The interface Map parameter value provider.
	 *
	 * @param <P> the type parameter
	 * @deprecated no usage in spring-jdbc-plus, to be removed.
	 */
	@Deprecated(since = "3.5.0", forRemoval = true)
	protected interface MapParameterValueProvider<P extends PersistentProperty<P>> {
		/**
		 * Gets parameter value.
		 *
		 * @param parameter the parameter
		 * @return the parameter value
		 */
		@Nullable
		Object getParameterValue(Parameter<?, P> parameter);
	}

	private static class EntityPathRelations {
		private final AggregatePath rootPath;
		private final Map<AggregatePath, EntityPathRelations> relations;

		/**
		 * Instantiates a new Entity path relations.
		 *
		 * @param rootPath  the root path
		 * @param relations the relations
		 */
		EntityPathRelations(
			AggregatePath rootPath,
			Map<AggregatePath, EntityPathRelations> relations) {

			this.rootPath = rootPath;
			this.relations = relations;
		}

		/**
		 * Gets root path.
		 *
		 * @return the root path
		 */
		public AggregatePath getRootPath() {
			return this.rootPath;
		}

		/**
		 * Gets relations.
		 *
		 * @return the relations
		 */
		public Map<AggregatePath, EntityPathRelations> getRelations() {
			return this.relations;
		}
	}

	private static class ExtractedRow {
		private final @Nullable Object parentId;
		private final @Nullable RelationalPersistentEntity<?> rootEntity;
		private final Map<String, Object> root;
		private final @Nullable Object rootId;
		private final @Nullable Object keyValue;
		private final MultiValueMap<AggregatePath, ExtractedRow> relations;

		/**
		 * Instantiates a new Extracted row.
		 *
		 * @param parentId   the parent id
		 * @param rootEntity the root entity
		 * @param root       the root
		 * @param rootId     the root id
		 * @param keyValue   the key value
		 * @param relations  the relations
		 */
		ExtractedRow(
			@Nullable Object parentId,
			@Nullable RelationalPersistentEntity<?> rootEntity,
			Map<String, Object> root,
			@Nullable Object rootId,
			@Nullable Object keyValue,
			MultiValueMap<AggregatePath, ExtractedRow> relations
		) {
			this.parentId = parentId;
			this.rootEntity = rootEntity;
			this.root = root;
			this.rootId = rootId;
			this.keyValue = keyValue;
			this.relations = relations;
		}

		/**
		 * Gets parent id.
		 *
		 * @return the parent id
		 */
		public @Nullable Object getParentId() {
			return this.parentId;
		}

		/**
		 * Gets root entity.
		 *
		 * @return the root entity
		 */
		public @Nullable RelationalPersistentEntity<?> getRootEntity() {
			return this.rootEntity;
		}

		/**
		 * Gets root.
		 *
		 * @return the root
		 */
		public Map<String, Object> getRoot() {
			return this.root;
		}

		/**
		 * Gets root id.
		 *
		 * @return the root id
		 */
		@Nullable
		public Object getRootId() {
			return this.rootId;
		}

		/**
		 * Gets relations.
		 *
		 * @return the relations
		 */
		public MultiValueMap<AggregatePath, ExtractedRow> getRelations() {
			return this.relations;
		}

		public @Nullable Object getPropertyValue(RelationalPersistentProperty property) {
			return this.root.get(property.getName());
		}

		public boolean hasValue(RelationalPersistentProperty property) {
			return !ObjectUtils.isEmpty(this.root.get(property.getName()));
		}

		/**
		 * Gets key value.
		 *
		 * @return the key value
		 */
		public @Nullable Object getKeyValue() {
			return this.keyValue;
		}
	}

	private static class RelationValue {
		private final @Nullable Object parentId;
		private final @Nullable Object valueId;
		private final @Nullable Object keyValue;
		private final Map<String, Object> value;

		/**
		 * Instantiates a new Relation value.
		 *
		 * @param parentId the parent id
		 * @param valueId  the value id
		 * @param keyValue the key value
		 * @param value    the value
		 */
		public RelationValue(
			@Nullable Object parentId,
			@Nullable Object valueId,
			@Nullable Object keyValue,
			Map<String, Object> value
		) {
			this.parentId = parentId;
			this.valueId = valueId;
			this.keyValue = keyValue;
			this.value = value;
		}

		/**
		 * Gets parent id.
		 *
		 * @return the parent id
		 */
		public @Nullable Object getParentId() {
			return this.parentId;
		}

		/**
		 * Gets value id.
		 *
		 * @return the value id
		 */
		public @Nullable Object getValueId() {
			return this.valueId;
		}

		/**
		 * Gets key value.
		 *
		 * @return the key value
		 */
		public @Nullable Object getKeyValue() {
			return this.keyValue;
		}

		/**
		 * Gets value.
		 *
		 * @return the value
		 */
		public Map<String, Object> getValue() {
			return this.value;
		}

		@Override
		public boolean equals(Object obj) {
			if (this == obj) {
				return true;
			}
			if (obj == null || getClass() != obj.getClass()) {
				return false;
			}
			RelationValue that = (RelationValue)obj;
			return Objects.equals(parentId, that.parentId)
				&& Objects.equals(valueId, that.valueId)
				&& Objects.equals(keyValue, that.keyValue)
				&& Objects.equals(value, that.value);
		}

		@Override
		public int hashCode() {
			return Objects.hash(parentId, valueId, keyValue, value);
		}

		private static RelationValue from(ExtractedRow rowValue) {
			return new RelationValue(
				rowValue.getParentId(),
				rowValue.getRootId(),
				rowValue.getKeyValue(),
				rowValue.getRoot()
			);
		}
	}

	private class SingleTableMapReadingContext {

		private final RelationalPersistentEntity<?> entity;

		private final AggregatePath rootPath;
		private final AggregatePath path;
		private final Identifier identifier;
		private final @Nullable Object key;

		private final JdbcPropertyValueProvider propertyValueProvider;
		private final JdbcBackReferencePropertyValueProvider backReferencePropertyValueProvider;
		private final RowDocument rowDocument;

		private SingleTableMapReadingContext(
			AggregatePath rootPath,
			RowDocument rowDocument,
			Identifier identifier,
			@Nullable Object key
		) {
			RelationalPersistentEntity<?> entity = rootPath.getLeafEntity();

			Assert.notNull(entity, "The rootPath must point to an entity.");

			this.entity = entity;
			this.rootPath = rootPath;
			this.path = getMappingContext().getAggregatePath(this.entity);
			this.identifier = identifier;
			this.key = key;
			this.propertyValueProvider = new JdbcPropertyValueProvider(path, rowDocument);
			this.backReferencePropertyValueProvider = new JdbcBackReferencePropertyValueProvider(path, rowDocument);
			this.rowDocument = rowDocument;
		}

		private SingleTableMapReadingContext(
			@Nullable RelationalPersistentEntity<?> entity,
			RowDocument rowDocument,
			AggregatePath rootPath,
			AggregatePath path,
			Identifier identifier,
			@Nullable Object key
		) {
			Assert.notNull(entity, "The rootPath must point to an entity.");

			this.entity = entity;
			this.rootPath = rootPath;
			this.path = path;
			this.identifier = identifier;
			this.key = key;
			this.propertyValueProvider = new JdbcPropertyValueProvider(path, rowDocument);
			this.backReferencePropertyValueProvider = new JdbcBackReferencePropertyValueProvider(path, rowDocument);
			this.rowDocument = rowDocument;
		}

		private SingleTableMapReadingContext(
			@Nullable RelationalPersistentEntity<?> entity,
			AggregatePath rootPath,
			AggregatePath path,
			Identifier identifier,
			@Nullable Object key,
			JdbcPropertyValueProvider propertyValueProvider,
			JdbcBackReferencePropertyValueProvider backReferencePropertyValueProvider,
			RowDocument rowDocument
		) {
			Assert.notNull(entity, "The rootPath must point to an entity.");

			this.entity = entity;
			this.rootPath = rootPath;
			this.path = path;
			this.identifier = identifier;
			this.key = key;

			this.propertyValueProvider = propertyValueProvider;
			this.backReferencePropertyValueProvider = backReferencePropertyValueProvider;
			this.rowDocument = rowDocument;
		}

		private SingleTableMapReadingContext extendBy(RelationalPersistentProperty property) {
			return new SingleTableMapReadingContext(
				getMappingContext().getRequiredPersistentEntity(property.getActualType()),
				/* rootPath.extendBy(property)*/ rootPath, path.append(property), identifier, key,
				propertyValueProvider.extendBy(property),
				backReferencePropertyValueProvider.extendBy(property),
				rowDocument
			);
		}

		/**
		 * Map row map.
		 *
		 * @return the map
		 */
		Map<String, Object> mapRow() {

			RelationalPersistentProperty idProperty = entity.getIdProperty();

			Object idValue = idProperty == null ? null : readFrom(idProperty);

			return createInstanceInternal(idValue);
		}

		private void populateProperties(Map<String, Object> map, @Nullable Object idValue) {
			entity.doWithAll(property -> {
				// skip absent simple properties
				if (isSimpleProperty(property) && getComplexIdentifierEntity(property) == null) {

					if (!propertyValueProvider.hasProperty(property)) {
						return;
					}
				}

				Object value = readOrLoadProperty(idValue, property);
				if (value == null) {
					return;
				}

				map.put(property.getName(), value);
			});
		}

		@Nullable
		private Object readOrLoadProperty(
			@Nullable Object id, RelationalPersistentProperty property) {

			RelationalPersistentEntity<?> identifierEntity = getComplexIdentifierEntity(property);
			if (identifierEntity != null) {
				return readComplexIdentifierFrom(property, identifierEntity);
			}

			if (property.isCollectionLike() && property.isEntity()) {
				return new ArrayList<>();
			} else if (property.isMap()) {
				return new HashMap<>();
			} else if (property.isEmbedded()) {
				return readEmbeddedEntityFrom(id, property);
			} else {
				return readFrom(property);
			}
		}

		@Nullable
		private Object readFrom(RelationalPersistentProperty property) {

			if (property.isEntity()) {
				return readEntityFrom(property);
			}

			Object value = propertyValueProvider.getPropertyValue(property);
			return value != null ? readValue(value, property.getTypeInformation()) : null;
		}

		@Nullable
		private Map<String, Object> readComplexIdentifierFrom(
			RelationalPersistentProperty property, RelationalPersistentEntity<?> identifierEntity) {

			SingleTableMapReadingContext newContext = new SingleTableMapReadingContext(
				identifierEntity, rootPath, path.append(property), identifier, key,
				propertyValueProvider.extendBy(property),
				backReferencePropertyValueProvider.extendBy(property),
				rowDocument
			);

			Map<String, Object> value = newContext.createInstanceInternal(null);
			return value.isEmpty() ? null : value;
		}

		@Nullable
		private Object readEmbeddedEntityFrom(
			@Nullable Object idValue, RelationalPersistentProperty property) {

			SingleTableMapReadingContext newContext = extendBy(property);

			if (shouldCreateEmptyEmbeddedInstance(property) || newContext.hasInstanceValues(idValue)) {
				return newContext.createInstanceInternal(idValue);
			}

			return null;
		}

		private boolean shouldCreateEmptyEmbeddedInstance(
			RelationalPersistentProperty property) {

			return property.shouldCreateEmptyEmbedded();
		}

		private boolean hasInstanceValues(@Nullable Object idValue) {

			RelationalPersistentEntity<?> persistentEntity = path.getRequiredLeafEntity();

			for (RelationalPersistentProperty embeddedProperty : persistentEntity) {

				// if the embedded contains Lists, Sets or Maps we consider it non-empty
				if (embeddedProperty.isQualified() || embeddedProperty.isAssociation()) {
					return true;
				}

				Object value = readOrLoadProperty(idValue, embeddedProperty);
				if (value != null) {
					return true;
				}
			}

			return false;
		}

		@Nullable
		private Object readEntityFrom(RelationalPersistentProperty property) {

			SingleTableMapReadingContext newContext = extendBy(property);
			RelationalPersistentEntity<?> entity = getMappingContext()
				.getRequiredPersistentEntity(property.getActualType());
			RelationalPersistentProperty idProperty = entity.getIdProperty();

			if (property.isIdProperty()) {
				return readEmbeddedEntityFrom(UUID.randomUUID().toString(), property);
			}

			Object idValue;

			if (idProperty != null) {
				idValue = newContext.readFrom(idProperty);
			} else {
				idValue = backReferencePropertyValueProvider.getPropertyValue(property);
			}

			if (idValue == null) {
				return null;
			}

			return newContext.createInstanceInternal(idValue);
		}

		private Map<String, Object> createInstanceInternal(@Nullable Object idValue) {
			Map<String, Object> map = new HashMap<>();
			populateProperties(map, idValue);
			return map;
		}

	}

	private class MapReadingContext<T> {

		private final RelationalPersistentEntity<T> entity;

		private final @Nullable Map<String, @Nullable Object> entityMap;
		private final AggregatePath path;

		@SuppressWarnings("unchecked")
		private MapReadingContext(
			AggregatePath rootPath,
			@Nullable Map<String, Object> entityMap
		) {
			RelationalPersistentEntity<T> entity = (RelationalPersistentEntity<T>)rootPath.getLeafEntity();

			Assert.notNull(entity, "The rootPath must point to an entity.");

			this.entity = entity;
			this.entityMap = entityMap;
			this.path = getMappingContext().getAggregatePath(this.entity);
		}

		private MapReadingContext(
			RelationalPersistentEntity<T> entity,
			@Nullable Map<String, @Nullable Object> entityMap,
			AggregatePath path
		) {
			this.entity = entity;
			this.entityMap = entityMap;
			this.path = path;
		}

		@SuppressWarnings({"rawtypes", "unchecked"})
		private <S> MapReadingContext<S> extendEntityBy(
			RelationalPersistentProperty property,
			@Nullable Map<String, @Nullable Object> entityMap
		) {
			return new MapReadingContext(
				getMappingContext().getRequiredPersistentEntity(property.getActualType()),
				entityMap,
				path.append(property)
			);
		}

		/**
		 * Map row t.
		 *
		 * @return the t
		 */
		T mapRow() {
			return createInstanceInternal();
		}

		private T populateProperties(T instance) {

			PersistentPropertyAccessor<T> propertyAccessor = getPropertyAccessor(entity, instance);

			InstanceCreatorMetadata<RelationalPersistentProperty> creatorMetadata =
				entity.getInstanceCreatorMetadata();

			entity.doWithAll(property -> {

				if (creatorMetadata != null
					&& creatorMetadata.isCreatorParameter(property)) {
					return;
				}

				// skip absent simple properties
				if (isSimpleProperty(property)) {
					if (this.entityMap == null || !this.entityMap.containsKey(property.getName())) {
						return;
					}
				}

				Object value = readOrLoadProperty(property);
				propertyAccessor.setProperty(property, value);
			});

			return propertyAccessor.getBean();
		}

		@Nullable
		private Object readOrLoadProperty(
			RelationalPersistentProperty property
		) {
			RelationalPersistentEntity<?> identifierEntity = getComplexIdentifierEntity(property);
			if (identifierEntity != null) {
				return readComplexIdentifierFrom(property, identifierEntity);
			}

			if (property.isMap()) {
				return this.readMapFrom(property);
			} else if (property.isCollectionLike() && property.isEntity()) {
				return this.readCollectionFrom(property);
			} else if (property.isEmbedded()) {
				return readEmbeddedEntityFrom(property);
			} else {
				return readFrom(property);
			}
		}

		@Nullable
		private Object readFrom(RelationalPersistentProperty property) {

			if (property.isEntity()) {
				return readEntityFrom(property);
			}

			Object value = getObjectFromResultSet(property.getName());
			return value != null ? readValue(value, property.getTypeInformation()) : null;
		}

		@SuppressWarnings({"rawtypes", "unchecked"})
		private @Nullable Object readComplexIdentifierFrom(
			RelationalPersistentProperty property,
			RelationalPersistentEntity<?> identifierEntity
		) {
			if (this.entityMap == null) {
				return null;
			}

			Map<String, @Nullable Object> value = (Map<String, @Nullable Object>)this.entityMap.get(property.getName());
			if (value == null) {
				return null;
			}

			MapReadingContext<?> newContext = new MapReadingContext(identifierEntity, value, path.append(property));

			return readValue(AggregateReference.to(newContext.createInstanceInternal()), property.getTypeInformation());
		}

		@SuppressWarnings("unchecked")
		private @Nullable Object readEmbeddedEntityFrom(
			RelationalPersistentProperty property
		) {
			if (this.entityMap == null) {
				return null;
			}

			Object value = this.entityMap.get(property.getName());
			MapReadingContext<?> newContext = extendEntityBy(property, (Map<String, Object>)value);

			if (shouldCreateEmptyEmbeddedInstance(property) || newContext.hasInstanceValues()) {
				return newContext.createInstanceInternal();
			}

			return null;
		}

		private boolean shouldCreateEmptyEmbeddedInstance(
			RelationalPersistentProperty property
		) {
			return property.shouldCreateEmptyEmbedded();
		}

		private boolean hasInstanceValues() {

			RelationalPersistentEntity<?> persistentEntity = path.getLeafEntity();
			if (persistentEntity == null) {
				return false;
			}

			for (RelationalPersistentProperty embeddedProperty : persistentEntity) {

				// if the embedded contains Lists, Sets or Maps we consider it non-empty
				if (embeddedProperty.isQualified() || embeddedProperty.isAssociation()) {
					return true;
				}

				Object value = readOrLoadProperty(embeddedProperty);
				if (value != null) {
					return true;
				}
			}

			return false;
		}

		@SuppressWarnings("unchecked")
		private @Nullable Object readEntityFrom(RelationalPersistentProperty property) {
			if (this.entityMap == null) {
				return null;
			}

			Map<String, @Nullable Object> value = (Map<String, @Nullable Object>)this.entityMap.get(property.getName());
			return this.readEntityFrom(property, value);
		}

		private @Nullable Object readEntityFrom(
			RelationalPersistentProperty property,
			@Nullable Map<String, @Nullable Object> value
		) {
			if (value == null) {
				return null;
			}

			MapReadingContext<?> newContext = extendEntityBy(property, value);
			RelationalPersistentEntity<?> entity = getMappingContext()
				.getRequiredPersistentEntity(property.getActualType());
			RelationalPersistentProperty idProperty = entity.getIdProperty();

			Object idValue;

			if (idProperty != null) {
				idValue = newContext.readOrLoadProperty(idProperty);
			} else {
				idValue = newContext.getObjectFromResultSet(property.getName());
			}

			if (idValue == null) {
				return null;
			}

			return newContext.createInstanceInternal();
		}

		private Map<Object, @Nullable Object> readMapFrom(RelationalPersistentProperty property) {
			if (this.entityMap == null) {
				return new HashMap<>();
			}

			@SuppressWarnings("unchecked")
			Map<Object, @Nullable Map<String, @Nullable Object>> mapValues = (Map<Object, Map<String, Object>>)
				this.entityMap.get(property.getName());
			if (mapValues == null) {
				return new HashMap<>();
			}

			return mapValues.entrySet().stream()
				.map(entry -> new HashMap.SimpleEntry<>(
					entry.getKey(), this.readEntityFrom(property, entry.getValue())))
				.collect(toMap(Map.Entry::getKey, Map.Entry::getValue));
		}

		private List<Object> readCollectionFrom(RelationalPersistentProperty property) {
			if (this.entityMap == null) {
				return new ArrayList<>();
			}

			@SuppressWarnings("unchecked")
			Iterable<Map<String, Object>> collectionValues = (Iterable<Map<String, Object>>)
				this.entityMap.get(property.getName());
			if (collectionValues == null) {
				return new ArrayList<>();
			}

			return Streamable.of(collectionValues).stream()
				.map(value -> Optional.ofNullable(this.readEntityFrom(property, value)))
				.filter(Optional::isPresent)
				.map(Optional::get)
				.collect(toList());
		}

		private @Nullable Object getObjectFromResultSet(String propertyName) {
			if (this.entityMap == null) {
				return null;
			}

			return this.entityMap.get(propertyName);
		}

		private T createInstanceInternal() {

			InstanceCreatorMetadata<RelationalPersistentProperty> creatorMetadata =
				entity.getInstanceCreatorMetadata();
			ParameterValueProvider<RelationalPersistentProperty> provider;

			if (creatorMetadata != null && creatorMetadata.hasParameters() && this.entityMap != null) {
				ValueExpressionEvaluator expressionEvaluator = valueExpressionEvaluatorFactory.create(this.entityMap);
				provider = new ValueExpressionParameterValueProvider<>(expressionEvaluator, getConversionService(),
					new ResultSetParameterValueProvider(entity));
			} else {
				provider = NoOpParameterValueProvider.INSTANCE;
			}

			//noinspection DataFlowIssue
			T instance = getEntityInstantiators().getInstantiatorFor(entity)
				.createInstance(entity, new ConvertingParameterValueProvider<>(provider::getParameterValue));

			return entity.requiresPropertyPopulation() ? populateProperties(instance) : instance;
		}

		/**
		 * {@link ParameterValueProvider} that reads a simple property or materializes an object for a
		 * {@link RelationalPersistentProperty}.
		 *
		 * @see #readOrLoadProperty(RelationalPersistentProperty)
		 * @since 2.1
		 */
		private class ResultSetParameterValueProvider implements ParameterValueProvider<RelationalPersistentProperty> {

			private final RelationalPersistentEntity<?> entity;

			public ResultSetParameterValueProvider(RelationalPersistentEntity<?> entity) {
				this.entity = entity;
			}

			/*
			 * (non-Javadoc)
			 * @see org.springframework.data.mapping.model.ParameterValueProvider#getParameterValue()
			 */
			@SuppressWarnings("unchecked")
			@Override
			public <P> @Nullable P getParameterValue(Parameter<P, RelationalPersistentProperty> parameter) {

				String parameterName = parameter.getName();

				Assert.notNull(parameterName,
					"A constructor parameter name must not be null to be used with Spring Data JDBC");

				RelationalPersistentProperty property = entity.getRequiredPersistentProperty(parameterName);
				return (P)readOrLoadProperty(property);
			}
		}
	}

	enum NoOpParameterValueProvider implements ParameterValueProvider<RelationalPersistentProperty> {

		INSTANCE;

		@Override
		public <T> @Nullable T getParameterValue(Parameter<T, RelationalPersistentProperty> parameter) {
			return null;
		}
	}

	/**
	 * COPY OF {@link MappingRelationalConverter.ConvertingParameterValueProvider}
	 */
	class ConvertingParameterValueProvider<P extends PersistentProperty<P>> implements ParameterValueProvider<P> {
		private final Function<Parameter<?, P>, @Nullable Object> delegate;

		ConvertingParameterValueProvider(Function<Parameter<?, P>, @Nullable Object> delegate) {
			Assert.notNull(delegate, "Delegate must not be null");
			this.delegate = delegate;
		}

		@SuppressWarnings("unchecked")
		public <T> @Nullable T getParameterValue(Parameter<T, P> parameter) {
			return (T)AggregateResultJdbcConverter.this.readValue(this.delegate.apply(parameter), parameter.getType());
		}
	}
}
