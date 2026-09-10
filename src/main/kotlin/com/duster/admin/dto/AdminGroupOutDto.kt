package com.duster.admin.dto

data class AdminGroupOutDto(
    val id: Long,
    val name: String,
    val ownerId: Int?,
    val ownerDeviseId: String?,
    val members: List<AdminClientMemberDto>,
    val pendingInvites: List<AdminClientMemberDto>,
    val invited: Boolean
)
