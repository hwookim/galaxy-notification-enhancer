package dev.galaxy.filter

import org.junit.Assert.*
import org.junit.Test

class GroupMentionsTest {
    private val groups = setOf("팀", "dev-team")

    @Test fun exactGroup() {
        assertTrue(onlyRegisteredGroup(" @DEV-team: review", groups))
        assertTrue(onlyRegisteredGroup("@팀 확인", groups))
        assertTrue(onlyRegisteredGroup("<!subteam^S123|@dev-team> review", groups))
    }

    @Test fun ambiguousMessagesAreKept() {
        listOf(null, "", "@dev-team2", "person@팀", "quoted @팀", "@팀.abc", "@팀 hello…",
            "@팀 @me", "@팀 <@U123>", "@팀 @channel", "@me @팀", "@other", "@팀 <!here>")
            .forEach { assertFalse(it, onlyRegisteredGroup(it, groups)) }
        assertFalse(onlyRegisteredGroup("@팀", emptySet()))
    }

    @Test fun rejectsBroadcastHandles() {
        listOf("@channel", "@Here", "@everyone", "@", "@x y", "@@x").forEach {
            assertNull(groupHandle(it))
        }
        assertEquals("dev-team", groupHandle(" @DEV-team "))
    }
}
