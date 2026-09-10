package com.duster.admin

import com.duster.admin.dto.AdminClientCreateInDto
import com.duster.admin.dto.AdminClientOutDto
import com.duster.admin.dto.AdminGroupRefDto
import com.duster.database.ClientRepository
import com.duster.database.GroupAccessService
import com.duster.database.GroupService
import com.duster.database.data.client.Client
import com.duster.database.data.client.Role
import com.duster.security.ClientPasswords
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.Authentication
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

@RestController
@RequestMapping("/admin/api/clients")
class AdminRestService(
    private val clientRepository: ClientRepository,
    private val passwordEncoder: PasswordEncoder,
    private val groupAccessService: GroupAccessService,
    private val groupService: GroupService
) {

    @GetMapping
    @Transactional(readOnly = true)
    fun getAll(authentication: Authentication): List<AdminClientOutDto> {
        val actor = groupAccessService.requireActor(authentication)
        return groupAccessService.visibleClients(actor).map { it.toOutDto() }
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    fun getOne(@PathVariable id: Int, authentication: Authentication): AdminClientOutDto {
        val actor = groupAccessService.requireActor(authentication)
        val client = clientRepository.findById(id).orElseThrow {
            ResponseStatusException(HttpStatus.NOT_FOUND, "Client id=$id not found")
        }
        groupAccessService.assertCanSee(actor, client)
        return client.toOutDto()
    }

    @PostMapping
    @Transactional
    fun create(
        @RequestBody body: AdminClientCreateInDto,
        authentication: Authentication
    ): ResponseEntity<AdminClientOutDto> {
        val actor = groupAccessService.requireActor(authentication)
        if (body.deviseId.isBlank()) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "deviseId is required")
        }
        if (clientRepository.existsByDeviseId(body.deviseId)) {
            throw ResponseStatusException(HttpStatus.CONFLICT, "deviseId already exists: ${body.deviseId}")
        }
        if (body.password.isBlank()) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "password is required")
        }
        val role = parseRole(body.role)
        assertCanAssignRole(actor, role)
        val client = Client().apply {
            id = 0
            deviseId = body.deviseId.trim()
            password = encodeForStore(body.password)
            this.role = role
            description = body.description
            groupList = mutableListOf()
            inviteGroupList = mutableListOf()
        }
        val saved = clientRepository.save(client)
        if (groupAccessService.isPerson(saved.role)) {
            groupService.createPersonalGroup(saved)
        }
        groupService.assignCreatedClientToGroups(actor, saved, body.groupIds)
        val reloaded = clientRepository.findById(saved.id).orElse(saved)
        return ResponseEntity.status(HttpStatus.CREATED).body(reloaded.toOutDto())
    }

    @PutMapping("/{id}")
    @Transactional
    fun update(
        @PathVariable id: Int,
        @RequestBody body: Client,
        authentication: Authentication
    ): AdminClientOutDto {
        val actor = groupAccessService.requireActor(authentication)
        val existing = clientRepository.findById(id).orElseThrow {
            ResponseStatusException(HttpStatus.NOT_FOUND, "Client id=$id not found")
        }
        groupAccessService.assertCanSee(actor, existing)
        assertCanEdit(actor, existing)
        if (body.deviseId.isBlank()) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "deviseId is required")
        }
        if (clientRepository.existsByDeviseIdAndIdNot(body.deviseId, id)) {
            throw ResponseStatusException(HttpStatus.CONFLICT, "deviseId already exists: ${body.deviseId}")
        }
        if (body.role != existing.role) {
            assertCanAssignRole(actor, body.role)
            if (actor.role != Role.SUPER_MAN && groupAccessService.isPerson(existing.role)) {
                throw ResponseStatusException(HttpStatus.FORBIDDEN, "Cannot change another person's role")
            }
        }
        existing.deviseId = body.deviseId
        existing.password = encodeForUpdate(body.password, existing.password)
        existing.role = body.role
        existing.description = body.description
        val saved = clientRepository.save(existing)
        if (groupAccessService.isPerson(saved.role)) {
            groupService.createPersonalGroup(saved)
        }
        return saved.toOutDto()
    }

    @DeleteMapping("/{id}")
    @Transactional
    fun remove(@PathVariable id: Int, authentication: Authentication): ResponseEntity<Void> {
        val actor = groupAccessService.requireActor(authentication)
        val existing = clientRepository.findById(id).orElseThrow {
            ResponseStatusException(HttpStatus.NOT_FOUND, "Client id=$id not found")
        }
        groupAccessService.assertCanSee(actor, existing)
        assertCanEdit(actor, existing)
        groupService.deleteOwnedGroupsOf(existing)
        clientRepository.deleteById(id)
        return ResponseEntity.noContent().build()
    }

    private fun assertCanAssignRole(actor: Client, role: Role) {
        if (actor.role == Role.SUPER_MAN) return
        if (role == Role.DEVISE) return
        throw ResponseStatusException(HttpStatus.FORBIDDEN, "MAN can only create or assign role DEVISE")
    }

    private fun parseRole(raw: String): Role {
        return try {
            Role.valueOf(raw.trim())
        } catch (_: IllegalArgumentException) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid role: $raw")
        }
    }

    private fun assertCanEdit(actor: Client, target: Client) {
        if (actor.role == Role.SUPER_MAN) return
        if (target.id == actor.id) return
        if (groupAccessService.isPerson(target.role)) {
            throw ResponseStatusException(HttpStatus.FORBIDDEN, "Cannot edit another person")
        }
    }

    private fun Client.toOutDto(): AdminClientOutDto =
        AdminClientOutDto(
            id = id,
            deviseId = deviseId,
            role = role.name,
            description = description,
            groups = groupList.mapNotNull { g ->
                val gid = g.id ?: return@mapNotNull null
                AdminGroupRefDto(gid, g.name.orEmpty())
            },
            pendingInvites = inviteGroupList.mapNotNull { g ->
                val gid = g.id ?: return@mapNotNull null
                AdminGroupRefDto(gid, g.name.orEmpty())
            }
        )

    private fun encodeForStore(raw: String): String =
        if (ClientPasswords.looksLikeBcrypt(raw)) raw else passwordEncoder.encode(raw)!!

    private fun encodeForUpdate(raw: String, current: String): String {
        if (raw.isBlank()) return current
        return if (ClientPasswords.looksLikeBcrypt(raw)) raw else passwordEncoder.encode(raw)!!
    }
}
