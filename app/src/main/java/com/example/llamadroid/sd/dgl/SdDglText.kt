package com.example.llamadroid.sd.dgl

import java.math.BigDecimal

/**
 * Literal and script-assembly helpers for Diffusion Graph Language (stable-diffusion.cpp `-M dgl`).
 *
 * Every user-controlled value (paths, prompts) goes through [dglString]; numbers go through
 * [dglNumber]/[dglInt] so the output never depends on the device locale and never contains
 * exponent notation.
 */
internal fun dglString(value: String): String {
    val out = StringBuilder(value.length + 2)
    out.append('"')
    for (ch in value) {
        when {
            ch == '"' -> out.append("\\\"")
            ch == '\\' -> out.append("\\\\")
            ch == '\n' -> out.append("\\n")
            ch == '\r' -> out.append("\\r")
            ch == '\t' -> out.append("\\t")
            ch == '\b' -> out.append("\\b")
            ch == '\u000C' -> out.append("\\f")
            ch.code < 0x20 || ch.code == 0x7F || ch == ' ' || ch == ' ' ->
                out.append("\\u").append(String.format(java.util.Locale.ROOT, "%04x", ch.code))
            else -> out.append(ch)
        }
    }
    return out.append('"').toString()
}

internal fun dglNumber(value: Double): String {
    require(value.isFinite()) { "DGL numbers must be finite" }
    return plainDecimal(value.toString())
}

internal fun dglNumber(value: Float): String {
    require(value.isFinite()) { "DGL numbers must be finite" }
    // Float.toString keeps the short decimal the user typed (0.8f -> "0.8") instead of widening to double.
    return plainDecimal(value.toString())
}

private fun plainDecimal(text: String): String =
    BigDecimal(text).stripTrailingZeros().toPlainString().let { if ('.' in it) it else "$it.0" }

internal fun dglInt(value: Int): String = value.toString()

internal fun dglInt(value: Long): String = value.toString()

internal fun dglBool(value: Boolean): String = if (value) "true" else "false"

internal fun dglIntList(values: List<Int>): String = values.joinToString(prefix = "[", postfix = "]", separator = ", ")

/** Assembles `var { ... }`, helper functions and `fn main()` in the layout used by the upstream examples. */
internal class DglScript(private val title: String) {
    private val variables = LinkedHashMap<String, String>()
    private val functions = mutableListOf<String>()
    private val body = StringBuilder()

    fun variable(name: String, literal: String) {
        require(name.matches(Regex("[a-z][a-z0-9_]*"))) { "Invalid DGL variable name: $name" }
        check(variables.put(name, literal) == null) { "Duplicate DGL variable: $name" }
    }

    fun string(name: String, value: String) = variable(name, dglString(value))

    fun number(name: String, value: Double) = variable(name, dglNumber(value))

    fun int(name: String, value: Int) = variable(name, dglInt(value))

    fun function(text: String) {
        functions += text.trimEnd('\n')
    }

    private val onceKeys = mutableSetOf<String>()

    /** Adds a helper function the first time [key] is seen (several features share `fit_canvas`). */
    fun functionOnce(key: String, text: String) {
        if (onceKeys.add(key)) function(text)
    }

    fun line(text: String = "") {
        if (text.isEmpty()) body.append('\n') else body.append("    ").append(text).append('\n')
    }

    fun render(): String = buildString {
        append("# version: 0.0.0\n")
        append("# ").append(title).append("\n\n")
        if (variables.isNotEmpty()) {
            append("var {\n")
            variables.forEach { (name, literal) -> append("    ").append(name).append(" = ").append(literal).append('\n') }
            append("}\n\n")
        }
        functions.forEach { append(it).append("\n\n") }
        append("fn main() {\n").append(body).append("}\n")
    }
}
