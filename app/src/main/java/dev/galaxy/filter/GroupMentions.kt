package dev.galaxy.filter

private val handle = Regex("""[\p{L}\p{N}_-]{1,80}""")
private val broadcasts = setOf("channel", "here", "everyone", "all")

fun groupHandle(input: String): String? {
    val name = input.trim().removePrefix("@").lowercase()
    return name.takeIf { handle.matches(it) && it !in broadcasts }
}

// Only match a leading, complete group handle. Never infer a group from a sender,
// conversation title, or Android notification group. Ambiguous text stays visible.
private val leadingGroup = Regex(
    """^@([\p{L}\p{N}_-]+)(?=$|\s|[:,!])|^<!subteam\^[A-Z0-9]+\|@([\p{L}\p{N}_-]+)>"""
)

fun onlyRegisteredGroup(text: CharSequence?, groups: Set<String>): Boolean {
    if (text.isNullOrBlank() || groups.isEmpty()) return false
    val body = text.toString().trimStart()
    val match = leadingGroup.find(body) ?: return false
    val name = groupHandle(match.groupValues[1].ifEmpty { match.groupValues[2] }) ?: return false
    if (name !in groups) return false
    val rest = body.substring(match.range.last + 1)
    return '@' !in rest && "<!" !in rest && '＠' !in rest &&
        !body.trimEnd().endsWith("…") && !body.trimEnd().endsWith("...")
}
