package com.navercorp.spring.data.jdbc.plus.sql.guide.pay;

import static org.assertj.core.api.BDDAssertions.then;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.jdbc.core.mapping.AggregateReference;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import com.navercorp.spring.data.jdbc.plus.sql.guide.pay.PayHistory.PayHistoryId;

@Transactional
@SpringBootTest
@ActiveProfiles("test")
class PayReceiptRepositoryTest {
	@Autowired
	PayReceiptRepository sut;

	@Test
	void findReceiptByIdWithCompositeIdReference() {
		// given
		PayHistoryId payHistoryId = new PayHistoryId(1L, 2L);
		PayReceipt receipt = sut.save(new PayReceipt(null, AggregateReference.to(payHistoryId)));

		// when
		var actual = sut.findReceiptById(receipt.id());

		// then
		then(actual).hasValueSatisfying(it -> then(it.payHistory().getId()).isEqualTo(payHistoryId));
	}

	@Test
	void findReceiptByIdWithoutReference() {
		// given
		PayReceipt receipt = sut.save(new PayReceipt(null, null));

		// when
		var actual = sut.findReceiptById(receipt.id());

		// then
		then(actual).hasValueSatisfying(it -> then(it.payHistory()).isNull());
	}
}
