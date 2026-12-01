package io.github.cst1.remindr.ai

import com.fasterxml.jackson.annotation.JsonPropertyDescription
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type

object Schemas {
    val mapper: ObjectMapper = ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)

    fun of(type: Class<*>): Map<String, Any> {
        val fields = type.declaredFields.filter { !Modifier.isStatic(it.modifiers) && !it.isSynthetic && !it.name.contains('$') }
        val properties = LinkedHashMap<String, Any>()
        fields.forEach { f ->
            val schema = typeSchema(f.genericType).toMutableMap()
            f.getAnnotation(JsonPropertyDescription::class.java)?.value?.let { schema["description"] = it }
            properties[f.name] = schema
        }
        return mapOf(
            "type" to "object",
            "properties" to properties,
            "required" to fields.map { it.name },
            "additionalProperties" to false,
        )
    }

    private fun typeSchema(t: Type): Map<String, Any> = when {
        t == String::class.java -> mapOf("type" to "string")
        t == java.lang.Boolean.TYPE || t == java.lang.Boolean::class.java -> mapOf("type" to "boolean")
        t == Integer.TYPE || t == java.lang.Long.TYPE || t == Integer::class.java || t == java.lang.Long::class.java -> mapOf("type" to "integer")
        t is ParameterizedType && List::class.java.isAssignableFrom(t.rawType as Class<*>) ->
            mapOf("type" to "array", "items" to typeSchema(t.actualTypeArguments.first().let { if (it is java.lang.reflect.WildcardType) it.upperBounds.first() else it }))
        t is Class<*> -> of(t)
        else -> mapOf("type" to "string")
    }

    fun <T> parse(json: String, type: Class<T>): T? {
        val start = json.indexOf('{')
        val end = json.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching { mapper.readValue(json.substring(start, end + 1), type) }.getOrNull()
    }
}
