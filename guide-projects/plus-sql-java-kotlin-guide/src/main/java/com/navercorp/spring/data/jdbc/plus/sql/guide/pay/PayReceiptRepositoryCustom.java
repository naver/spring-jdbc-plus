package com.navercorp.spring.data.jdbc.plus.sql.guide.pay;

import java.util.Optional;

public interface PayReceiptRepositoryCustom {
	Optional<PayReceipt> findReceiptById(long id);
}
