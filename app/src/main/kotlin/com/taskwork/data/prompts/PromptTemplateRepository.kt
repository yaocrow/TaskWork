package com.taskwork.data.prompts

import com.taskwork.data.prefs.AppPreferences
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * Owns the custom-template list. Built-ins are never written to storage, so upgrading the
 * catalog immediately updates every install without a migration.
 */
class PromptTemplateRepository(private val preferences: AppPreferences) {

    val templates: Flow<List<PromptTemplate>> =
        preferences.customPromptTemplates.map(PromptTemplateCatalog::merge)

    suspend fun add(title: String, prompt: String): Result<PromptTemplate> {
        val validated = PromptTemplateRules.validate(title, prompt)
        if (validated is PromptTemplateRules.Result.Invalid) {
            return Result.failure(IllegalArgumentException(validated.message))
        }
        validated as PromptTemplateRules.Result.Valid
        val current = preferences.customPromptTemplates.first()
        if (current.size >= PromptTemplateRules.MAX_CUSTOM_TEMPLATES) {
            return Result.failure(
                IllegalStateException(
                    "最多保存 ${PromptTemplateRules.MAX_CUSTOM_TEMPLATES} 个自定义模板"
                )
            )
        }
        val nameTaken = (PromptTemplateCatalog.builtIn + current).any {
            it.title.equals(validated.title, ignoreCase = true)
        }
        if (nameTaken) return Result.failure(IllegalArgumentException("已经有同名模板"))
        val created = PromptTemplate(
            id = "custom-${UUID.randomUUID()}",
            title = validated.title,
            prompt = validated.prompt,
            builtIn = false
        )
        preferences.setCustomPromptTemplates(current + created)
        return Result.success(created)
    }

    suspend fun update(id: String, title: String, prompt: String): Result<Unit> {
        if (PromptTemplateCatalog.isBuiltIn(id)) {
            return Result.failure(IllegalArgumentException("内置模板不能修改"))
        }
        val validated = PromptTemplateRules.validate(title, prompt)
        if (validated is PromptTemplateRules.Result.Invalid) {
            return Result.failure(IllegalArgumentException(validated.message))
        }
        validated as PromptTemplateRules.Result.Valid
        val current = preferences.customPromptTemplates.first()
        val index = current.indexOfFirst { it.id == id }
        if (index < 0) return Result.failure(IllegalArgumentException("模板不存在或已被删除"))
        val nameTaken = (PromptTemplateCatalog.builtIn + current.filterIndexed { i, _ -> i != index })
            .any { it.title.equals(validated.title, ignoreCase = true) }
        if (nameTaken) return Result.failure(IllegalArgumentException("已经有同名模板"))
        val updated = current[index].copy(
            title = validated.title,
            prompt = validated.prompt
        )
        preferences.setCustomPromptTemplates(current.toMutableList().also { it[index] = updated })
        return Result.success(Unit)
    }

    suspend fun delete(id: String): Result<Unit> {
        if (PromptTemplateCatalog.isBuiltIn(id)) {
            return Result.failure(IllegalArgumentException("内置模板不能删除"))
        }
        val current = preferences.customPromptTemplates.first()
        if (current.none { it.id == id }) {
            return Result.failure(IllegalArgumentException("模板不存在或已被删除"))
        }
        preferences.setCustomPromptTemplates(current.filterNot { it.id == id })
        return Result.success(Unit)
    }
}
