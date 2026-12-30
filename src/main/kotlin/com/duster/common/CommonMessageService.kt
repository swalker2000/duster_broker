package com.duster.common

import com.duster.database.GroupAccessService
import com.duster.database.MainRepository
import com.duster.security.AppSecurityProperties
import com.duster.database.data.message.DeliveryGuarantee
import com.duster.database.data.message.DeliveryStatus
import com.duster.transport.data.MessageConverter
import com.duster.transport.data.dto.consumer.ConsumerMessageInDto
import com.duster.transport.data.dto.consumer.ConsumerMessageOutDto
import com.duster.transport.data.dto.producer.ProducerDeliveryStatusOutDto
import com.duster.transport.data.dto.producer.message.ProducerMessageInDto
import com.duster.transport.data.dto.producer.message.ProducerMessageOutDto
import com.duster.transport.mqtt.cash.MessageSendTimeCash
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import java.util.Date
import java.util.Optional

/**
 * Общий сервис по работе с сообщениями без привязки к протоколу по которому мы их (сообщения) получили.
 */
@Service
class CommonMessageService {

    class CommonMessageServiceException(message: String) : RuntimeException(message)

    private val logger = LoggerFactory.getLogger(CommonMessageService::class.java)

    @Autowired
    private lateinit var mainRepository: MainRepository

    @Autowired
    private lateinit var messageSendTimeCash: MessageSendTimeCash

    //@Autowired
    //private lateinit var consumerMessagePublisher: com.duster.messagehandler.mqtt.publisher.ConsumerMessagePublisher

    @Autowired
    private lateinit var messageConverter : MessageConverter

    @Autowired
    private lateinit var messageStatusChangeHandler: MessageStatusChangeHandler

    @Autowired
    private lateinit var groupAccessService: GroupAccessService

    @Autowired
    private lateinit var appSecurityProperties: AppSecurityProperties


    /**
     * Периодичность, с которой мы отсылаем сообщения на 1 устройство.
     * (если слать слишком часто устройство может подвиснуть)
     */
    @Value("\${common.sendMessagePeriod}")
    private  var sendMessagePeriod: Long = -1L

val publisher = CommonPublisher

    /**
     * Обработчик события создания нового сообщения от producer к consumer
     * @return сообщение, содержащее id присвоенное сообщению
     */
    fun newProducerMessageIn(
        producerMessageIn : ProducerMessageInDto,
        deviseId : String,
        producerDeviseId: String? = null
    ) : Optional<ProducerMessageOutDto>
    {
        try{
        assertProducerCanSend(producerDeviseId, producerMessageIn, deviseId)
        fillProducerDeviseIdIfBlank(producerMessageIn, producerDeviseId)
        var message = messageConverter.getMessage(producerMessageIn, deviseId)
        val existsNotDeliveredMessages = mainRepository.existsByDeviseIdAndDeliveredFalse(deviseId)
        //WARN : если сообщение имеет DeliveryGuarantee ONLY_LAST, всем сообщения с данной командой для данного устройства
        //отправленные до этого будет проставлен статус доставки CANCELLED
        message = mainRepository.saveNewMessage(message)//нам очень важен id присваиваемый БД
        messageStatusChangeHandler.sendDeliveryStatusToProducerIfRequired(message)//:TODO сделать паралельно остальной обработке
        val consumerMessageOutDto: ConsumerMessageOutDto = messageConverter.getConsumerMessageOutDto(message)
        //Проверяем можно ли данному устройству отправить сейчас сообщение исходя из времени последней отправки?
        //Защита от ddos.
        val messageSendTimeCashAvailable =
            messageSendTimeCash.updateForDeviseIfAvailable(deviseId, sendMessagePeriod)
        if (messageSendTimeCashAvailable && !existsNotDeliveredMessages) {
            CommonPublisher.publishMessageToConsumer(deviseId, consumerMessageOutDto)
            //если гарантия доставки отсутсвует, проставляем метку, что сообщение доставлено
            if (message.deliveryGuarantee == DeliveryGuarantee.NO)
                mainRepository.updateDeliveryStatus(message.id, DeliveryStatus.UNKNOWN,
                    Date(System.currentTimeMillis())
                )
        } else {
            logger.warn("Can`t send message to [$deviseId] immediately.")
            if (!messageSendTimeCashAvailable)
                logger.warn("   - messageSendTimeCashAvailable is false")
            if (existsNotDeliveredMessages)
                logger.warn("   - existsNotDeliveredMessages is true")
        }
            return Optional.of(messageConverter.getProducerMessageOutDto(message))
    }
    catch (e : Exception) {
        if (e is org.springframework.web.server.ResponseStatusException) throw e
        logger.error(e.stackTraceToString())
        return Optional.empty()
    }
    }

    fun newConsumerMessageIn(consumerMessageInDto : ConsumerMessageInDto)
    {
        if (consumerMessageInDto.deliveryStatus!!.canReceiveFromConsumer) {
            messageStatusChangeHandler.updateDeliveryStatus(
                consumerMessageInDto.id,
                consumerMessageInDto.deliveryStatus!!,
                Date(System.currentTimeMillis())
            )
        }
        else{
            logger.error("Can' receive status ${consumerMessageInDto.deliveryStatus} from consumer!")
        }
    }


    fun getOldestMessageToConsumer(deviceId: String): Optional<ConsumerMessageOutDto> {
        return mainRepository.findOldestNotDeliveredMessageForDevise(deviceId)
            .map { messageConverter.getConsumerMessageOutDto(it) }
    }


    fun getDeliveryStatusStatus(messageId: Long) : Optional<ProducerDeliveryStatusOutDto>
    {
        return mainRepository.findDeliveredById(messageId)
            .map { ProducerDeliveryStatusOutDto(it) }
    }

    /**
     * Статус последнего сообщения с парой tmpId + producerDeviseId.
     * Нужен, когда producer не получил постоянный id (обрыв Wi‑Fi / mesh) и хочет подтвердить отправку.
     */
    fun getDeliveryStatusByTmpId(tmpId: Long, producerDeviseId: String): Optional<ProducerMessageOutDto> {
        if (tmpId == 0L || producerDeviseId.isBlank()) {
            return Optional.empty()
        }
        return mainRepository.findLatestByTmpIdAndProducer(tmpId, producerDeviseId)
            .map { messageConverter.getProducerMessageOutDto(it) }
    }

    private fun fillProducerDeviseIdIfBlank(
        producerMessageIn: ProducerMessageInDto,
        producerDeviseId: String?
    ) {
        val cert = producerMessageIn.messageBirthCertificate ?: return
        if (cert.producerDeviseId.isBlank() && !producerDeviseId.isNullOrBlank()) {
            producerMessageIn.messageBirthCertificate =
                com.duster.transport.data.dto.producer.message.MessageBirthCertificate(
                    cert.tmpId,
                    producerDeviseId
                )
        }
    }

    private fun assertProducerCanSend(
        producerDeviseId: String?,
        producerMessageIn: ProducerMessageInDto,
        targetDeviseId: String
    ) {
        if (appSecurityProperties.permitAll) return
        val senderId = producerDeviseId
            ?: producerMessageIn.messageBirthCertificate?.producerDeviseId?.takeIf { it.isNotBlank() }
            ?: return
        groupAccessService.assertCanSendToDevice(senderId, targetDeviseId)
    }
}