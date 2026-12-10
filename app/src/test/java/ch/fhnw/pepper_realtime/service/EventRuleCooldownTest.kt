package ch.fhnw.pepper_realtime.service

import ch.fhnw.pepper_realtime.data.*
import org.junit.Assert.*
import org.junit.Test

class EventRuleCooldownTest {

    private fun human(trackId: Int, name: String?): PerceptionData.HumanInfo =
        PerceptionData.HumanInfo().apply {
            this.trackId = trackId
            recognizedName = name
        }

    @Test
    fun `per-person cooldown blocks re-greeting same person even with new trackId and different casing`() {
        val engine = EventRuleEngine()
        engine.addRule(
            EventRule(
                id = "greet",
                name = "Greet",
                eventType = PersonEventType.PERSON_RECOGNIZED,
                actionType = RuleActionType.APPEND_AND_RESPOND,
                template = "Hello {personName}",
                cooldownMs = 300_000L,
                cooldownPerPerson = true
            )
        )
        val event = PersonEvent(PersonEventType.PERSON_RECOGNIZED)

        val aliceFirst = human(trackId = 1, name = "Alice")
        assertEquals("Hello Alice", engine.evaluate(event, aliceFirst, listOf(aliceFirst))?.resolvedTemplate)

        // Same person walks away and returns with a new trackId (and lowercase name) -> still blocked
        val aliceAgain = human(trackId = 42, name = " alice ")
        assertNull(engine.evaluate(event, aliceAgain, listOf(aliceAgain)))

        // Different person is greeted immediately despite Alice's cooldown
        val bob = human(trackId = 2, name = "Bob")
        assertEquals("Hello Bob", engine.evaluate(event, bob, listOf(bob))?.resolvedTemplate)

        // Bob is now also on cooldown
        val bobAgain = human(trackId = 99, name = "BOB")
        assertNull(engine.evaluate(event, bobAgain, listOf(bobAgain)))
    }

    @Test
    fun `global cooldown still blocks different person when cooldownPerPerson is false`() {
        val engine = EventRuleEngine()
        engine.addRule(
            EventRule(
                id = "greet-global",
                name = "Greet Global",
                eventType = PersonEventType.PERSON_RECOGNIZED,
                actionType = RuleActionType.APPEND_AND_RESPOND,
                template = "Hello {personName}",
                cooldownMs = 300_000L,
                cooldownPerPerson = false
            )
        )
        val event = PersonEvent(PersonEventType.PERSON_RECOGNIZED)

        val alice = human(trackId = 1, name = "Alice")
        val bob = human(trackId = 2, name = "Bob")
        assertNotNull(engine.evaluate(event, alice, listOf(alice)))
        assertNull(engine.evaluate(event, bob, listOf(bob)))
    }

    @Test
    fun `per-person cooldown falls back to trackId for unnamed people`() {
        val engine = EventRuleEngine()
        engine.addRule(
            EventRule(
                id = "appear",
                name = "Appear",
                eventType = PersonEventType.PERSON_APPEARED,
                actionType = RuleActionType.SILENT_UPDATE,
                template = "Saw someone",
                cooldownMs = 300_000L,
                cooldownPerPerson = true
            )
        )
        val event = PersonEvent(PersonEventType.PERSON_APPEARED)

        val track1 = human(trackId = 1, name = "Unknown")
        val track2 = human(trackId = 2, name = "")
        assertNotNull(engine.evaluate(event, track1, listOf(track1)))
        assertNull(engine.evaluate(event, track1, listOf(track1)))
        assertNotNull(engine.evaluate(event, track2, listOf(track2)))
    }

    @Test
    fun `toggling cooldownPerPerson on updateRule clears previous cooldown entries`() {
        val engine = EventRuleEngine()
        val rule = EventRule(
            id = "greet",
            name = "Greet",
            eventType = PersonEventType.PERSON_RECOGNIZED,
            actionType = RuleActionType.APPEND_AND_RESPOND,
            template = "Hello {personName}",
            cooldownMs = 300_000L,
            cooldownPerPerson = true
        )
        engine.addRule(rule)
        val event = PersonEvent(PersonEventType.PERSON_RECOGNIZED)
        val alice = human(trackId = 1, name = "Alice")
        assertNotNull(engine.evaluate(event, alice, listOf(alice)))
        assertNull(engine.evaluate(event, alice, listOf(alice)))

        engine.updateRule(rule.copy(cooldownPerPerson = false))
        assertNotNull(engine.evaluate(event, alice, listOf(alice)))
    }
}
