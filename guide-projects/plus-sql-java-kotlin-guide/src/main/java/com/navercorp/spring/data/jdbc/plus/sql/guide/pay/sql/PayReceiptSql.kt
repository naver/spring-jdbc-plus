package com.navercorp.spring.data.jdbc.plus.sql.guide.pay.sql

import com.navercorp.spring.data.jdbc.plus.sql.guide.pay.PayReceipt
import com.navercorp.spring.data.jdbc.plus.sql.support.SqlGeneratorSupport

class PayReceiptSql : SqlGeneratorSupport() {
    fun selectById() = """
        SELECT ${sql.columns(PayReceipt::class.java)}
        FROM ${sql.tables(PayReceipt::class.java)}
        WHERE id = :id
    """.trimIndent()
}
