package com.duster.admin.dto

data class AdminClientCreateInDto(
    val deviseId: String = "",
    val password: String = "",
    val role: String = "DEVISE",
    val description: String = "",
    val groupIds: List<Long> = emptyList()
)
