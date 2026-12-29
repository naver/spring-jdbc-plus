package com.navercorp.spring.data.jdbc.plus.sql.guide.pay;

import org.springframework.data.repository.CrudRepository;

public interface PayReceiptRepository extends CrudRepository<PayReceipt, Long>, PayReceiptRepositoryCustom {
}
