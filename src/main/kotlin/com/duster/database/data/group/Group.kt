package com.duster.database.data.group

import com.duster.database.data.client.Client
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table

/**
 * Группа, в которой может состоять Client
 */
@Entity
@Table(name = "client_groups")
class Group {
    @Id
    @GeneratedValue
    var id: Long? = null

    /**
     * Уникальное имя группы.
     */
    @Column(unique = true, nullable = false)
    var name: String? = null

    /**
     * Владелец группы.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id")
    var owner: Client? = null
}
