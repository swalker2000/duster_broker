package com.duster.database

import com.duster.database.data.client.Client
import com.duster.database.data.client.Role
import org.springframework.http.HttpStatus
import org.springframework.security.core.Authentication
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException

@Service
class GroupAccessService(
    private val clientRepository: ClientRepository
) {

    fun isPerson(role: Role): Boolean = role == Role.MAN || role == Role.SUPER_MAN

    fun requireActor(authentication: Authentication?): Client {
        val deviseId = authentication?.name?.takeIf { it.isNotBlank() }
            ?: throw ResponseStatusException(HttpStatus.UNAUTHORIZED)
        return clientRepository.findByDeviseId(deviseId)
            ?: throw ResponseStatusException(HttpStatus.UNAUTHORIZED)
    }

    fun findByDeviseId(deviseId: String): Client? = clientRepository.findByDeviseId(deviseId)

    fun sharesGroup(a: Client, b: Client): Boolean {
        val aIds = clientRepository.findGroupIdsByClientId(a.id).toSet()
        if (aIds.isEmpty()) return false
        val bIds = clientRepository.findGroupIdsByClientId(b.id).toSet()
        return aIds.any { it in bIds }
    }

    fun canSee(actor: Client, target: Client): Boolean {
        if (actor.role == Role.SUPER_MAN) return true
        if (actor.id == target.id) return true
        return sharesGroup(actor, target)
    }

    fun canSendTo(sender: Client, target: Client): Boolean {
        if (sender.role == Role.SUPER_MAN) return true
        if (sender.id == target.id) return true
        return sharesGroup(sender, target)
    }

    fun visibleClients(actor: Client): List<Client> {
        if (actor.role == Role.SUPER_MAN) {
            return clientRepository.findAll()
        }
        val groupIds = clientRepository.findGroupIdsByClientId(actor.id)
        if (groupIds.isEmpty()) {
            return listOf(actor)
        }
        val seen = clientRepository.findDistinctByGroupIds(groupIds).associateBy { it.id }.toMutableMap()
        seen.putIfAbsent(actor.id, actor)
        return seen.values.sortedBy { it.id }
    }

    fun visibleDeviseIds(actor: Client): Set<String> =
        visibleClients(actor).map { it.deviseId }.toSet()

    fun assertCanSee(actor: Client, target: Client) {
        if (!canSee(actor, target)) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND, "Client id=${target.id} not found")
        }
    }

    fun assertCanSendToDevice(producerDeviseId: String, targetDeviseId: String) {
        if (producerDeviseId == targetDeviseId) return
        val sender = clientRepository.findByDeviseId(producerDeviseId)
            ?: throw ResponseStatusException(HttpStatus.FORBIDDEN, "Unknown producer: $producerDeviseId")
        val target = clientRepository.findByDeviseId(targetDeviseId)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown device: $targetDeviseId")
        if (!canSendTo(sender, target)) {
            throw ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "Sender is not in a shared group with device $targetDeviseId"
            )
        }
    }
}
