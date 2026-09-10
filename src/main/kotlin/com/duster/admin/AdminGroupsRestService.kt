package com.duster.admin

import com.duster.admin.dto.AdminClientMemberDto
import com.duster.admin.dto.AdminGroupAddResultDto
import com.duster.admin.dto.AdminGroupCreateInDto
import com.duster.admin.dto.AdminGroupMemberInDto
import com.duster.admin.dto.AdminGroupOutDto
import com.duster.database.GroupAccessService
import com.duster.database.GroupService
import com.duster.database.data.client.Client
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.Authentication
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
@RequestMapping("/admin/api/groups")
class AdminGroupsRestService(
    private val groupAccessService: GroupAccessService,
    private val groupService: GroupService
) {

    @GetMapping
    fun list(authentication: Authentication): List<AdminGroupOutDto> {
        val actor = groupAccessService.requireActor(authentication)
        return groupService.listDetails(actor).map { it.toDto() }
    }

    @GetMapping("/{id}")
    fun getOne(@PathVariable id: Long, authentication: Authentication): AdminGroupOutDto {
        val actor = groupAccessService.requireActor(authentication)
        return groupService.details(actor, id).toDto()
    }

    @PostMapping
    fun create(
        @RequestBody body: AdminGroupCreateInDto,
        authentication: Authentication
    ): ResponseEntity<AdminGroupOutDto> {
        val actor = groupAccessService.requireActor(authentication)
        val created = groupService.create(actor, body.name)
        val id = created.id ?: throw ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR)
        return ResponseEntity.status(HttpStatus.CREATED).body(groupService.details(actor, id).toDto())
    }

    @PutMapping("/{id}")
    fun rename(
        @PathVariable id: Long,
        @RequestBody body: AdminGroupCreateInDto,
        authentication: Authentication
    ): AdminGroupOutDto {
        val actor = groupAccessService.requireActor(authentication)
        groupService.rename(actor, id, body.name)
        return groupService.details(actor, id).toDto()
    }

    @DeleteMapping("/{id}")
    fun remove(@PathVariable id: Long, authentication: Authentication): ResponseEntity<Void> {
        val actor = groupAccessService.requireActor(authentication)
        groupService.delete(actor, id)
        return ResponseEntity.noContent().build()
    }

    @PostMapping("/{id}/members")
    fun addMember(
        @PathVariable id: Long,
        @RequestBody body: AdminGroupMemberInDto,
        authentication: Authentication
    ): AdminGroupAddResultDto {
        val actor = groupAccessService.requireActor(authentication)
        if (body.deviseId.isBlank()) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "deviseId is required")
        }
        val result = groupService.addOrInvite(actor, id, body.deviseId)
        return AdminGroupAddResultDto(invited = result.invited)
    }

    @DeleteMapping("/{id}/members/{clientId}")
    fun removeMember(
        @PathVariable id: Long,
        @PathVariable clientId: Int,
        authentication: Authentication
    ): ResponseEntity<Void> {
        val actor = groupAccessService.requireActor(authentication)
        groupService.removeMember(actor, id, clientId)
        return ResponseEntity.noContent().build()
    }

    @DeleteMapping("/{id}/invites/{clientId}")
    fun cancelInvite(
        @PathVariable id: Long,
        @PathVariable clientId: Int,
        authentication: Authentication
    ): ResponseEntity<Void> {
        val actor = groupAccessService.requireActor(authentication)
        groupService.cancelInvite(actor, id, clientId)
        return ResponseEntity.noContent().build()
    }

    @PostMapping("/{id}/accept")
    fun accept(@PathVariable id: Long, authentication: Authentication): AdminGroupOutDto {
        val actor = groupAccessService.requireActor(authentication)
        groupService.acceptInvite(actor, id)
        return groupService.details(actor, id).toDto()
    }

    @PostMapping("/{id}/decline")
    fun decline(@PathVariable id: Long, authentication: Authentication): ResponseEntity<Void> {
        val actor = groupAccessService.requireActor(authentication)
        groupService.declineInvite(actor, id)
        return ResponseEntity.noContent().build()
    }

    private fun GroupService.GroupDetails.toDto(): AdminGroupOutDto =
        AdminGroupOutDto(
            id = id,
            name = name,
            ownerId = ownerId,
            ownerDeviseId = ownerDeviseId,
            members = members.map { it.toMemberDto() },
            pendingInvites = pendingInvites.map { it.toMemberDto() },
            invited = invited
        )

    private fun Client.toMemberDto(): AdminClientMemberDto =
        AdminClientMemberDto(
            id = id,
            deviseId = deviseId,
            role = role.name,
            description = description
        )
}
