package com.duster.transport.data.dto.producer.message

/**
 * MQTT-запрос статуса по временному id.
 * Если [producerDeviseId] пустой, брокер берёт id из топика `producer/ask-status/{producerDeviceId}`.
 */
data class ProducerAskStatusByTmpIdDto(
    var tmpId: Long = 0,
    var producerDeviseId: String? = null
)
