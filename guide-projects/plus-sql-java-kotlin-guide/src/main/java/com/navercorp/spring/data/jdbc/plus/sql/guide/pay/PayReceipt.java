package com.navercorp.spring.data.jdbc.plus.sql.guide.pay;

import org.jspecify.annotations.Nullable;
import org.springframework.data.annotation.Id;
import org.springframework.data.jdbc.core.mapping.AggregateReference;
import org.springframework.data.relational.core.mapping.Table;

import lombok.With;

import com.navercorp.spring.data.jdbc.plus.sql.guide.pay.PayHistory.PayHistoryId;

@Table("n_pay_receipt")
public record PayReceipt(
	@Id
	@With
	@Nullable Long id,

	@Nullable AggregateReference<PayHistory, PayHistoryId> payHistory
) {
}
