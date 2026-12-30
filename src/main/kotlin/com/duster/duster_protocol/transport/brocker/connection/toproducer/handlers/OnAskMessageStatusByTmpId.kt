package com.duster.duster_protocol.transport.brocker.connection.toproducer.handlers

import com.duster.duster_protocol.messagefactory.bytearray.parse.dto.ProducerDeliveryStatusFrame

fun interface OnAskMessageStatusByTmpId {

    fun onAskMessageStatusByTmpId(
        sessionDeviseId: String,
        tmpId: Long,
        producerDeviseId: String
    ): ProducerDeliveryStatusFrame
}
