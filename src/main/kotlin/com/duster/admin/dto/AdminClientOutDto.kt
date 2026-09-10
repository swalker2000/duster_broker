package com.duster.admin.dto

data class AdminClientOutDto(
    val id: Int,
    val deviseId: String,
    val role: String,
    val description: String,
    val groups: List<AdminGroupRefDto>,
    val pendingInvites: List<AdminGroupRefDto>
)
