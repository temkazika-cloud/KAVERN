package com.pocketbrain.ai

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectIntakeRulesTest {
    @Test
    fun vagueZombieGameRequestStartsInterviewBeforeCodeGeneration() {
        val interview = ProjectIntakeRules.questionnaire(
            "Создай код про игру зомби апокалипсис"
        )

        assertNotNull(interview)
        assertTrue(interview!!.contains("Пока код не генерирую"))
        assertTrue(interview.contains("Платформа"))
        assertTrue(interview.contains("Движок"))
        assertTrue(interview.contains("2D или 3D"))
    }

    @Test
    fun detailedGameSpecificationCanProceedWithoutInterview() {
        val question = "Создай игру для Android на Godot, 3D, вид от первого лица, survival, " +
            "крафт и инвентарь, pixel стиль, сенсорное управление"
        assertNull(ProjectIntakeRules.questionnaire(question))
    }

    @Test
    fun explicitNoQuestionsRequestCanProceed() {
        assertNull(
            ProjectIntakeRules.questionnaire(
                "Создай игру про зомби, без вопросов, сам выбери технологии и механику"
            )
        )
    }

    @Test
    fun unrelatedCodeRequestDoesNotTriggerGameInterview() {
        assertNull(ProjectIntakeRules.questionnaire("Напиши калькулятор на Kotlin"))
    }

    @Test
    fun partialInterviewAnswerKeepsInterviewActive() {
        val interview = ProjectIntakeRules.questionnaire("Для игры: Android, Godot, 3D")
        assertNotNull(interview)
        assertTrue(interview!!.contains("Камера"))
    }

    @Test
    fun interviewFieldsAreUniqueAndIncludeMultiSelectMechanics() {
        val fields = ProjectIntakeRules.interviewFields
        assertTrue(fields.size >= 8)
        assertTrue(fields.map { it.key }.distinct().size == fields.size)
        assertTrue(fields.any { it.key == "systems" && it.multiple && it.options.isNotEmpty() })
        assertTrue(fields.all { it.options.isNotEmpty() })
    }

    @Test
    fun completedInteractiveSpecificationCanProceed() {
        val answer = "Для игры: Платформа: Android; Движок / язык: Godot / GDScript; " +
            "Формат: 3D; Камера: От первого лица; Геймплей: Выживание; " +
            "Механики: Крафт, Инвентарь; Графика: Пиксельная; Управление: Сенсорное"
        assertNull(ProjectIntakeRules.questionnaire(answer))
    }
}
