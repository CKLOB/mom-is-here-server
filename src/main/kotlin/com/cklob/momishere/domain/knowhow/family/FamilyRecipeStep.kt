package com.cklob.momishere.domain.knowhow.family

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table

/** 조리 단계 하나. stepOrder는 1부터 센다. */
@Entity
@Table(name = "family_recipe_step")
class FamilyRecipeStep(
    @Column(nullable = false)
    val recipeId: Long,
    @Column(nullable = false)
    val stepOrder: Int,
    @Column(nullable = false, length = 500)
    val content: String,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
