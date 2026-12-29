package com.navercorp.spring.data.jdbc.plus.sql.guide.pay;

import java.util.Optional;

import com.navercorp.spring.data.jdbc.plus.sql.guide.pay.sql.PayReceiptSql;
import com.navercorp.spring.data.jdbc.plus.sql.provider.EntityJdbcProvider;
import com.navercorp.spring.data.jdbc.plus.sql.support.JdbcRepositorySupport;

public class PayReceiptRepositoryImpl extends JdbcRepositorySupport<PayReceipt>
	implements PayReceiptRepositoryCustom {

	private final PayReceiptSql sqls;

	public PayReceiptRepositoryImpl(EntityJdbcProvider entityJdbcProvider) {
		super(PayReceipt.class, entityJdbcProvider);
		this.sqls = sqls(PayReceiptSql::new);
	}

	@Override
	public Optional<PayReceipt> findReceiptById(long id) {
		return findOne(
			sqls.selectById(),
			mapParameterSource()
				.addValue("id", id)
		);
	}
}
