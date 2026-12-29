package com.navercorp.spring.data.plus.sql.gen.column;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.AggregatePath;
import org.springframework.data.relational.core.mapping.RelationalMappingContext;
import org.springframework.data.relational.core.mapping.Table;

class TbInfoTest {
	private final RelationalMappingContext context = new RelationalMappingContext();

	@Test
	void createWithRootPath() {
		AggregatePath root = this.rootPath(Order.class);

		TbInfo actual = TbInfo.create(root);

		assertThat(actual.path()).isEmpty();
		assertThat(actual.table()).isEqualTo("n_order");
		assertThat(actual.alias()).isEqualTo("n_order");
	}

	@Test
	void createWithListPath() {
		AggregatePath path = this.path(Order.class, "items");

		TbInfo actual = TbInfo.create(path);

		assertThat(actual.path()).isEqualTo("items");
		assertThat(actual.table()).isEqualTo("n_order_item");
		assertThat(actual.alias()).isEqualTo("items");
	}

	@Test
	void createWithNestedPath() {
		AggregatePath path = this.path(Order.class, "items", "option");

		TbInfo actual = TbInfo.create(path);

		assertThat(actual.path()).isEqualTo("items.option");
		assertThat(actual.table()).isEqualTo("n_item_option");
		assertThat(actual.alias()).isEqualTo("items_option");
	}

	private AggregatePath rootPath(Class<?> type) {
		return this.context.getAggregatePath(this.context.getRequiredPersistentEntity(type));
	}

	private AggregatePath path(Class<?> rootType, String... propertyNames) {
		AggregatePath path = this.rootPath(rootType);
		for (String propertyName : propertyNames) {
			path = path.append(path.getRequiredLeafEntity().getRequiredPersistentProperty(propertyName));
		}
		return path;
	}

	@Table("n_order")
	static class Order {
		static final String CONSTANT = "constant";

		@Id
		Long id;

		List<OrderItem> items;
	}

	@Table("n_order_item")
	static class OrderItem {
		@Id
		Long id;

		ItemOption option;
	}

	@Table("n_item_option")
	static class ItemOption {
		String value;
	}
}
