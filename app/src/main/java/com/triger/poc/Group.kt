package com.triger.poc

/** Модель группового чата (P2P, gossip topic). */
class Group(
    id: String?,
    name: String?,
    topicId: String?,
    createdAt: Long
) {
    @JvmField
    val id: String = id ?: ""

    @JvmField
    val name: String = name ?: ""

    @JvmField
    val topicId: String = topicId ?: ""

    @JvmField
    val createdAt: Long = createdAt

    override fun toString(): String = "Group{$id,$name,$topicId}"
}
