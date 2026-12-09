package com.cklob.momishere.domain.knowhow.family

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table

@Entity
@Table(name = "family_recipe_ingredient")
class FamilyRecipeIngredient(
    @Column(nullable = false)
    val recipeId: Long,
    @Column(nullable = false, length = 50)
    val name: String,
    @Column(length = 50)
    val quantity: String? = null,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
