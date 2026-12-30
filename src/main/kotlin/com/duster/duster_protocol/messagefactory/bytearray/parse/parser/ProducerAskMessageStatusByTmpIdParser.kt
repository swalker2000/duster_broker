package com.duster.duster_protocol.messagefactory.bytearray.parse.parser

import com.duster.duster_protocol.messagefactory.bytearray.parse.dto.ProducerAskStatusByTmpId
import com.duster.duster_protocol.messagefactory.transport.constant.DbpMessageType

/**
 * Парсер [DbpMessageType.PRODUCER_ASK_MESSAGE_STATUS_BY_TMP_ID].
 * Payload: tmpId[8] + producerDeviseIdLen[2 LE] + producerDeviseId UTF-8.
 */
object ProducerAskMessageStatusByTmpIdParser : AbstractParser<ProducerAskStatusByTmpId>() {

    override val dbpMessageType: DbpMessageType = DbpMessageType.PRODUCER_ASK_MESSAGE_STATUS_BY_TMP_ID
    override val minPayloadSize: Int = 10

    override fun parsePayload(payload: List<Int>): ProducerAskStatusByTmpId? {
        val tmpId = getLong(payload, 0)
        val producer = readUtf8(payload, 8) ?: return null
        if (producer.second != payload.size) {
            return null
        }
        return ProducerAskStatusByTmpId(tmpId = tmpId, producerDeviseId = producer.first)
    }
}
