package com.duster.database

import com.duster.database.data.group.Group
import org.springframework.data.jpa.repository.JpaRepository

interface GroupRepository : JpaRepository<Group, Long> {
    fun findByName(name: String): Group?
    fun existsByName(name: String): Boolean
    fun existsByNameAndIdNot(name: String, id: Long): Boolean
    fun findAllByOwner_Id(ownerId: Int): List<Group>
}
