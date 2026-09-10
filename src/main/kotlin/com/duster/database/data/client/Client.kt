package com.duster.database.data.client

import com.duster.database.data.group.Group
import com.duster.database.data.savedmessages.SavedMessage
import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonProperty
import jakarta.persistence.CascadeType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.JoinTable
import jakarta.persistence.ManyToMany
import jakarta.persistence.OneToMany
import jakarta.persistence.Table

/**
 * Описывает подключаемое устройство или мясного пользователя его логины и пароли.
 */
@Table
@Entity
class Client {
    /**
     * Уникальный ID конкретного устройства. Не используется в dto классах.
     */
    @Id
    @GeneratedValue
    var id : Int = 0

    /**
     * Имя устройства оно же Id устройства которому мы шлем сообщение. По нему выполняем авторизацию.
     */
    @Column(nullable = false, unique = true)
    var deviseId : String = ""

    /**
     * Список групп, в которых состоит клиент.
     *  - клиент может отправлять сообщения только в те группы, в которых он сам состоит.
     *  - клиент - пользователь может видеть только те устройства, которые состоят в одной из его групп.
     *  - при создании нового клиента USER для него автоматически создается его собственная группа
     *  - клиент USER может создавать и удалять группы, добавлять в группы, где он владелец других клиентов.
     */
    @JsonIgnore
    @ManyToMany
    @JoinTable(
        name = "client_group_members",
        joinColumns = [JoinColumn(name = "client_id")],
        inverseJoinColumns = [JoinColumn(name = "group_id")]
    )
    var groupList: MutableList<Group> = mutableListOf()

    /**
     * Список групп, в которые клиент USER был приглашен, но в которые он еще не вступил.
     * :todo - подумать как развязать сущность устройства от сущности человека
     */
    @JsonIgnore
    @ManyToMany
    @JoinTable(
        name = "client_group_invites",
        joinColumns = [JoinColumn(name = "client_id")],
        inverseJoinColumns = [JoinColumn(name = "group_id")]
    )
    var inviteGroupList: MutableList<Group> = mutableListOf()

    /**
     * Пароль или хеш пароля по которому устройство авторизуется.
     */
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @Column(nullable = false)
    var password : String = ""

    /**
     * Роль пользователя.
     */
    @Column(nullable = false)
    var role = Role.DEVISE


    /**
     * Текстовое описание.
     * (что за устройство)
     */
    @Column(nullable = false)
    var description = ""

    /**
     * Список сохраненных сообщений для клиента.
     * Не сериализуется в JSON — иначе цикл Client ↔ SavedMessage даёт превышение глубины вложенности.
     */
    @JsonIgnore
    @OneToMany(mappedBy = "client", cascade = [(CascadeType.ALL)])
    var savedMessage : List<SavedMessage> = emptyList()
}