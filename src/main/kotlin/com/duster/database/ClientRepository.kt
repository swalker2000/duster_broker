package com.duster.database

import com.duster.database.data.client.Client
import com.duster.database.data.client.Role
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface ClientRepository : JpaRepository<Client, Int> {
    fun findByDeviseId(deviseId: String): Client?
    fun existsByDeviseId(deviseId: String): Boolean
    fun existsByDeviseIdAndIdNot(deviseId: String, id: Int): Boolean
    fun existsByRole(role: Role): Boolean

    @Query("select g.id from Client c join c.groupList g where c.id = :clientId")
    fun findGroupIdsByClientId(@Param("clientId") clientId: Int): List<Long>

    @Query("select distinct c from Client c join c.groupList g where g.id in :groupIds")
    fun findDistinctByGroupIds(@Param("groupIds") groupIds: Collection<Long>): List<Client>

    @Query("select c from Client c join c.groupList g where g.id = :groupId")
    fun findMembersByGroupId(@Param("groupId") groupId: Long): List<Client>

    @Query("select c from Client c join c.inviteGroupList g where g.id = :groupId")
    fun findInviteesByGroupId(@Param("groupId") groupId: Long): List<Client>
}