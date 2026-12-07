package com.example.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.example.ui.theme.AntigravityExtendedColors

/**
 * Lightweight, zero-dependency syntax highlighter for mobile code blocks supporting
 * Kotlin, Java, Python, TypeScript/JavaScript, Shell/Bash, JSON, Go, Rust, and C/C++.
 */
object SyntaxHighlighter {

    private val commonKeywords = setOf(
        "val", "var", "fun", "class", "object", "interface", "data", "sealed", "enum",
        "override", "private", "public", "protected", "internal", "suspend", "inline",
        "return", "if", "else", "when", "for", "while", "do", "try", "catch", "finally",
        "throw", "import", "package", "companion", "lateinit", "by", "true", "false", "null",
        "def", "async", "await", "from", "as", "with", "yield", "lambda", "pass", "None", "True", "False",
        "const", "let", "function", "export", "default", "type", "extends", "implements", "new", "this",
        "fn", "pub", "mut", "struct", "impl", "trait", "match", "use", "mod", "crate", "enum",
        "func", "go", "defer", "chan", "select", "range", "map", "int", "void", "auto", "echo", "export", "fi", "then"
    )

    private val tokenRegex = Regex(
        pattern = """(//[^\n]*|#[^\n]*|/\*[\s\S]*?\*/)|("(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*')|(@[A-Za-z_][A-Za-z0-9_]*)|(\b\d+(?:\.\d+)?[fFLuU]?\b)|(\b[A-Z][A-Za-z0-9_]*\b)|(\b[a-z_][A-Za-z0-9_]*\b)"""
    )

    fun highlight(
        code: String,
        language: String,
        colors: AntigravityExtendedColors
    ): AnnotatedString = buildAnnotatedString {
        append(code)
        addStyle(SpanStyle(color = colors.syntaxPlain), 0, code.length)

        val isHashCommentLang = language.lowercase() in setOf("python", "py", "bash", "sh", "zsh", "yaml", "yml", "toml")

        for (match in tokenRegex.findAll(code)) {
            val range = match.range
            val start = range.first
            val end = range.last + 1

            when {
                match.groups[1] != null -> {
                    val commentText = match.groups[1]!!.value
                    if (commentText.startsWith("#") && !isHashCommentLang) {
                        // C/C++ preprocessor or color literal
                        addStyle(SpanStyle(color = colors.syntaxAnnotation), start, end)
                    } else {
                        addStyle(
                            SpanStyle(color = colors.syntaxComment, fontStyle = FontStyle.Italic),
                            start,
                            end
                        )
                    }
                }

                match.groups[2] != null -> {
                    addStyle(SpanStyle(color = colors.syntaxString), start, end)
                }

                match.groups[3] != null -> {
                    addStyle(SpanStyle(color = colors.syntaxAnnotation), start, end)
                }

                match.groups[4] != null -> {
                    addStyle(SpanStyle(color = colors.syntaxNumber), start, end)
                }

                match.groups[5] != null -> {
                    val token = match.groups[5]!!.value
                    if (token in commonKeywords) {
                        addStyle(
                            SpanStyle(color = colors.syntaxKeyword, fontWeight = FontWeight.Medium),
                            start,
                            end
                        )
                    } else {
                        addStyle(SpanStyle(color = colors.syntaxType), start, end)
                    }
                }

                match.groups[6] != null -> {
                    val word = match.groups[6]!!.value
                    if (word in commonKeywords) {
                        addStyle(
                            SpanStyle(color = colors.syntaxKeyword, fontWeight = FontWeight.Medium),
                            start,
                            end
                        )
                    }
                }
            }
        }
    }
}
