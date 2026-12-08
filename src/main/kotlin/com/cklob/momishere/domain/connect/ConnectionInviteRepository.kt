package com.cklob.momishere.domain.connect

import org.springframework.data.jpa.repository.JpaRepository

interface ConnectionInviteRepository : JpaRepository<ConnectionInvite, Long> {
    fun findByCode(code: String): ConnectionInvite?

    fun existsByCode(code: String): Boolean
}
