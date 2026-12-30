package com.duster.duster_protocol.messagefactory.bytearray.parse.dto

/**
 * Запрос статуса по временному id producer.
 * Пустой [producerDeviseId] на стороне брокера заменяется адресом логина producer-сессии.
 */
data class ProducerAskStatusByTmpId(
    val tmpId: Long,
    val producerDeviseId: String
)
