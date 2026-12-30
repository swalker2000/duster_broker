package com.duster.pd

import com.duster.database.data.message.DeliveryGuarantee
import com.duster.transport.data.dto.producer.message.MessageBirthCertificate
import com.duster.transport.data.dto.producer.message.ProducerMessageInDto
import com.duster.transport.data.dto.producer.message.ProducerMessageOutDto
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TmpIdStatusRestTest {

    @LocalServerPort
    private var restPort: Int = 0

    private val om = jacksonObjectMapper()
    private val http: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build()

    @Test
    fun getMessageStatusByTmpId_returnsLatestMatch() {
        val tmpId = 9001L
        val producerId = "mesh-producer"
        val first = publish("lamp-kitchen", tmpId, producerId, "first")
        Thread.sleep(20)
        val second = publish("lamp-kitchen", tmpId, producerId, "second")
        assertTrue(second.id > first.id)

        val status = getByTmpId(tmpId, producerId)
        assertEquals(second.id, status.id)
        assertEquals(tmpId, status.tmpId)
        assertEquals(second.deliveryStatus, status.deliveryStatus)
    }

    private fun publish(
        consumerId: String,
        tmpId: Long,
        producerId: String,
        command: String
    ): ProducerMessageOutDto {
        val body = om.writeValueAsString(
            ProducerMessageInDto().apply {
                believerGuarantee = DeliveryGuarantee.RECEIPT_CONFIRMATION
                this.command = command
                messageBirthCertificate = MessageBirthCertificate(tmpId, producerId)
                data = mapOf("n" to 1)
            }
        )
        val request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:$restPort/producer/request/$consumerId"))
            .timeout(Duration.ofSeconds(20))
            .header("Content-Type", "application/json")
            .PUT(HttpRequest.BodyPublishers.ofString(body))
            .build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        assertEquals(200, response.statusCode(), response.body())
        return om.readValue(response.body())
    }

    private fun getByTmpId(tmpId: Long, producerId: String): ProducerMessageOutDto {
        val uri = URI.create(
            "http://127.0.0.1:$restPort/producer/getMessageStatusByTmpId/$tmpId?producerDeviseId=$producerId"
        )
        val request = HttpRequest.newBuilder(uri)
            .timeout(Duration.ofSeconds(20))
            .header("Accept", "application/json")
            .GET()
            .build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        assertEquals(200, response.statusCode(), response.body())
        return om.readValue(response.body())
    }
}
