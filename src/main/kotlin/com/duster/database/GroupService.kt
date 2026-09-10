package com.duster.database

import com.duster.database.data.client.Client
import com.duster.database.data.client.Role
import com.duster.database.data.group.Group
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.server.ResponseStatusException

@Service
class GroupService(
    private val groupRepository: GroupRepository,
    private val clientRepository: ClientRepository,
    private val groupAccessService: GroupAccessService
) {

    fun listVisible(actor: Client): List<Group> {
        if (actor.role == Role.SUPER_MAN) {
            return groupRepository.findAll()
        }
        val byId = linkedMapOf<Long, Group>()
        clientRepository.findGroupIdsByClientId(actor.id).forEach { id ->
            groupRepository.findById(id).ifPresent { byId[id] = it }
        }
        val actorLoaded = clientRepository.findById(actor.id).orElse(actor)
        actorLoaded.inviteGroupList.forEach { g ->
            g.id?.let { byId.putIfAbsent(it, g) }
        }
        groupRepository.findAllByOwner_Id(actor.id).forEach { g ->
            g.id?.let { byId[it] = g }
        }
        return byId.values.toList()
    }

    fun getVisible(actor: Client, groupId: Long): Group {
        val group = groupRepository.findById(groupId).orElseThrow {
            ResponseStatusException(HttpStatus.NOT_FOUND, "Group id=$groupId not found")
        }
        if (!canSeeGroup(actor, group)) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND, "Group id=$groupId not found")
        }
        return group
    }

    fun canSeeGroup(actor: Client, group: Group): Boolean {
        if (actor.role == Role.SUPER_MAN) return true
        if (group.owner?.id == actor.id) return true
        val gid = group.id ?: return false
        if (gid in clientRepository.findGroupIdsByClientId(actor.id)) return true
        val loaded = clientRepository.findById(actor.id).orElse(actor)
        return loaded.inviteGroupList.any { it.id == gid }
    }

    fun isOwnerOrSuper(actor: Client, group: Group): Boolean =
        actor.role == Role.SUPER_MAN || group.owner?.id == actor.id

    @Transactional
    fun create(actor: Client, rawName: String): Group {
        if (!groupAccessService.isPerson(actor.role)) {
            throw ResponseStatusException(HttpStatus.FORBIDDEN, "Only MAN or SUPER_MAN can create groups")
        }
        val name = rawName.trim()
        if (name.isBlank()) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "name is required")
        }
        if (groupRepository.existsByName(name)) {
            throw ResponseStatusException(HttpStatus.CONFLICT, "Group name already exists: $name")
        }
        val owner = clientRepository.findById(actor.id).orElse(actor)
        val group = Group().apply {
            this.name = name
            this.owner = owner
        }
        val saved = groupRepository.save(group)
        addMemberDirect(owner, saved)
        return saved
    }

    @Transactional
    fun createPersonalGroup(client: Client): Group {
        val existing = groupRepository.findAllByOwner_Id(client.id).firstOrNull()
        if (existing != null) {
            val loaded = clientRepository.findById(client.id).orElse(client)
            if (loaded.groupList.none { it.id == existing.id }) {
                addMemberDirect(loaded, existing)
            }
            return existing
        }
        val base = "personal:${client.deviseId}"
        var name = base
        var n = 2
        while (groupRepository.existsByName(name)) {
            name = "$base-$n"
            n++
        }
        val owner = clientRepository.findById(client.id).orElse(client)
        val group = Group().apply {
            this.name = name
            this.owner = owner
        }
        val saved = groupRepository.save(group)
        addMemberDirect(owner, saved)
        return saved
    }

    @Transactional
    fun addCreatedDeviceToActorGroup(actor: Client, device: Client) {
        val group = groupRepository.findAllByOwner_Id(actor.id).firstOrNull()
            ?: createPersonalGroup(actor)
        val loadedDevice = clientRepository.findById(device.id).orElse(device)
        addMemberDirect(loadedDevice, group)
    }

    /**
     * Добавляет только что созданного клиента в указанные группы.
     * Если список пуст и создаётся DEVISE пользователем MAN — клиент попадает в личную группу автора.
     */
    @Transactional
    fun assignCreatedClientToGroups(actor: Client, client: Client, groupIds: List<Long>) {
        val ids = groupIds.distinct().filter { it > 0 }
        if (ids.isEmpty()) {
            if (client.role == Role.DEVISE && actor.role != Role.SUPER_MAN) {
                addCreatedDeviceToActorGroup(actor, client)
            }
            return
        }
        ids.forEach { groupId ->
            val group = getVisible(actor, groupId)
            if (!isOwnerOrSuper(actor, group)) {
                throw ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Only the group owner can add a client to group id=$groupId"
                )
            }
            val loaded = clientRepository.findById(client.id).orElse(client)
            addMemberDirect(loaded, group)
        }
    }

    @Transactional
    fun rename(actor: Client, groupId: Long, rawName: String): Group {
        val group = getVisible(actor, groupId)
        if (!isOwnerOrSuper(actor, group)) {
            throw ResponseStatusException(HttpStatus.FORBIDDEN, "Only the group owner can rename the group")
        }
        val name = rawName.trim()
        if (name.isBlank()) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "name is required")
        }
        val id = group.id ?: groupId
        if (groupRepository.existsByNameAndIdNot(name, id)) {
            throw ResponseStatusException(HttpStatus.CONFLICT, "Group name already exists: $name")
        }
        group.name = name
        return groupRepository.save(group)
    }

    @Transactional
    fun delete(actor: Client, groupId: Long) {
        val group = getVisible(actor, groupId)
        if (!isOwnerOrSuper(actor, group)) {
            throw ResponseStatusException(HttpStatus.FORBIDDEN, "Only the group owner can delete the group")
        }
        unlinkEveryone(group)
        groupRepository.delete(group)
    }

    @Transactional
    fun deleteOwnedGroupsOf(client: Client) {
        groupRepository.findAllByOwner_Id(client.id).forEach { group ->
            unlinkEveryone(group)
            groupRepository.delete(group)
        }
        val loaded = clientRepository.findById(client.id).orElse(client)
        loaded.groupList.clear()
        loaded.inviteGroupList.clear()
        clientRepository.save(loaded)
    }

    /**
     * Добавление клиента в группу.
     * Человека (MAN/SUPER_MAN) владелец-MAN приглашает; SUPER_MAN добавляет сразу.
     * Устройства (DEVISE) владелец добавляет сразу.
     */
    @Transactional
    fun addOrInvite(actor: Client, groupId: Long, targetDeviseId: String): AddResult {
        val group = getVisible(actor, groupId)
        if (!isOwnerOrSuper(actor, group)) {
            throw ResponseStatusException(HttpStatus.FORBIDDEN, "Only the group owner can add members")
        }
        val target = clientRepository.findByDeviseId(targetDeviseId.trim())
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Client not found: $targetDeviseId")
        if (target.groupList.any { it.id == group.id }) {
            throw ResponseStatusException(HttpStatus.CONFLICT, "Client already in the group")
        }
        val invite = groupAccessService.isPerson(target.role) && actor.role != Role.SUPER_MAN
        if (invite) {
            if (target.inviteGroupList.none { it.id == group.id }) {
                target.inviteGroupList.add(group)
                clientRepository.save(target)
            }
            return AddResult(invited = true)
        }
        target.inviteGroupList.removeAll { it.id == group.id }
        addMemberDirect(target, group)
        return AddResult(invited = false)
    }

    @Transactional
    fun removeMember(actor: Client, groupId: Long, memberClientId: Int) {
        val group = getVisible(actor, groupId)
        val selfLeave = actor.id == memberClientId
        if (!selfLeave && !isOwnerOrSuper(actor, group)) {
            throw ResponseStatusException(HttpStatus.FORBIDDEN, "Only the group owner can remove members")
        }
        val member = clientRepository.findById(memberClientId).orElseThrow {
            ResponseStatusException(HttpStatus.NOT_FOUND, "Client id=$memberClientId not found")
        }
        val changed = member.groupList.removeAll { it.id == group.id }
        if (!changed) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND, "Client is not a member of the group")
        }
        clientRepository.save(member)
    }

    @Transactional
    fun cancelInvite(actor: Client, groupId: Long, inviteeClientId: Int) {
        val group = getVisible(actor, groupId)
        if (!isOwnerOrSuper(actor, group)) {
            throw ResponseStatusException(HttpStatus.FORBIDDEN, "Only the group owner can cancel invites")
        }
        val invitee = clientRepository.findById(inviteeClientId).orElseThrow {
            ResponseStatusException(HttpStatus.NOT_FOUND, "Client id=$inviteeClientId not found")
        }
        val changed = invitee.inviteGroupList.removeAll { it.id == group.id }
        if (!changed) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND, "No pending invite for this client")
        }
        clientRepository.save(invitee)
    }

    @Transactional
    fun acceptInvite(actor: Client, groupId: Long) {
        val group = groupRepository.findById(groupId).orElseThrow {
            ResponseStatusException(HttpStatus.NOT_FOUND, "Group id=$groupId not found")
        }
        val loaded = clientRepository.findById(actor.id).orElseThrow {
            ResponseStatusException(HttpStatus.UNAUTHORIZED)
        }
        if (loaded.inviteGroupList.none { it.id == group.id }) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "No invite to this group")
        }
        loaded.inviteGroupList.removeAll { it.id == group.id }
        addMemberDirect(loaded, group)
    }

    @Transactional
    fun declineInvite(actor: Client, groupId: Long) {
        val loaded = clientRepository.findById(actor.id).orElseThrow {
            ResponseStatusException(HttpStatus.UNAUTHORIZED)
        }
        val changed = loaded.inviteGroupList.removeAll { it.id == groupId }
        if (!changed) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "No invite to this group")
        }
        clientRepository.save(loaded)
    }

    @Transactional(readOnly = true)
    fun details(actor: Client, groupId: Long): GroupDetails {
        val group = getVisible(actor, groupId)
        return toDetails(actor, group)
    }

    @Transactional(readOnly = true)
    fun listDetails(actor: Client): List<GroupDetails> =
        listVisible(actor).map { toDetails(actor, it) }

    fun members(group: Group): List<Client> {
        val id = group.id ?: return emptyList()
        return clientRepository.findMembersByGroupId(id)
    }

    fun invitees(actor: Client, group: Group): List<Client> {
        if (!isOwnerOrSuper(actor, group)) return emptyList()
        val id = group.id ?: return emptyList()
        return clientRepository.findInviteesByGroupId(id)
    }

    private fun toDetails(actor: Client, group: Group): GroupDetails {
        val owner = group.owner
        val loadedActor = clientRepository.findById(actor.id).orElse(actor)
        val invited = loadedActor.inviteGroupList.any { it.id == group.id }
        return GroupDetails(
            id = group.id ?: 0L,
            name = group.name.orEmpty(),
            ownerId = owner?.id,
            ownerDeviseId = owner?.deviseId,
            members = members(group),
            pendingInvites = invitees(actor, group),
            invited = invited
        )
    }

    data class GroupDetails(
        val id: Long,
        val name: String,
        val ownerId: Int?,
        val ownerDeviseId: String?,
        val members: List<Client>,
        val pendingInvites: List<Client>,
        val invited: Boolean
    )

    private fun addMemberDirect(client: Client, group: Group) {
        if (client.groupList.none { it.id == group.id }) {
            client.groupList.add(group)
        }
        client.inviteGroupList.removeAll { it.id == group.id }
        clientRepository.save(client)
    }

    private fun unlinkEveryone(group: Group) {
        val gid = group.id ?: return
        clientRepository.findMembersByGroupId(gid).forEach { member ->
            member.groupList.removeAll { it.id == gid }
            clientRepository.save(member)
        }
        clientRepository.findInviteesByGroupId(gid).forEach { invitee ->
            invitee.inviteGroupList.removeAll { it.id == gid }
            clientRepository.save(invitee)
        }
    }

    data class AddResult(val invited: Boolean)
}
