package com.cklob.momishere.domain.share

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface SharedPostReportRepository : JpaRepository<SharedPostReport, Long> {
    @Modifying
    @Query("DELETE FROM SharedPostReport r WHERE r.createdAt < :cutoff")
    fun deleteAllByCreatedAtBefore(cutoff: Instant): Int
}
