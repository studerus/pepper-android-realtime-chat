package ch.fhnw.pepper_realtime.data

import java.util.UUID

/**
 * Event types that can trigger rules.
 * Currently focused on person-related events from HumanAwareness.
 */
enum class PersonEventType(val displayName: String, val description: String) {
    PERSON_RECOGNIZED("Person Recognized", "A known person was identified by face recognition"),
    PERSON_APPEARED("Person Appeared", "A new person entered the robot's field of view"),
    PERSON_DISAPPEARED("Person Disappeared", "A person left the robot's field of view"),
    PERSON_LOOKING("Person Looking", "A person started looking at the robot"),
    PERSON_STOPPED_LOOKING("Person Stopped Looking", "A person stopped looking at the robot"),
    PERSON_APPROACHED_CLOSE("Person Approached Close", "A person came within 1.5 meters"),
    PERSON_APPROACHED_INTERACTION("Person Approached Interaction", "A person came within 3 meters"),
    CONVERSATION_IDLE("Conversation idle", "No user input while listening with an open microphone")
}

/**
 * Operators for rule conditions.
 */
enum class ConditionOperator(val displayName: String, val symbol: String) {
    EQUALS("equals", "="),
    NOT_EQUALS("not equals", "≠"),
    GREATER_THAN("greater than", ">"),
    LESS_THAN("less than", "<"),
    CONTAINS("contains", "∋")
}

/**
 * A condition that must be met for a rule to trigger.
 * Multiple conditions are AND-linked.
 */
data class RuleCondition(
    val field: String,
    val operator: ConditionOperator,
    val value: String
) {
    companion object {
        /**
         * Available fields for conditions with their expected types.
         * Note: The head-based perception system provides limited fields compared to QiSDK.
         * Age, gender, emotion, engagement, and smile are NOT available (require QiSDK PeoplePerception).
         */
        val availableFields = mapOf(
            "personName" to FieldInfo("Person Name", FieldType.STRING),
            "distance" to FieldInfo("Distance (m)", FieldType.NUMBER),
            "isLooking" to FieldInfo("Is Looking at Robot", FieldType.BOOLEAN),
            "gazeDuration" to FieldInfo("Gaze Duration (ms)", FieldType.NUMBER),
            "trackAge" to FieldInfo("Track Age (ms)", FieldType.NUMBER),
            "peopleCount" to FieldInfo("People Count", FieldType.NUMBER),
            "robotState" to FieldInfo("Robot State", FieldType.STRING)
            // Note: robotState accepts values: IDLE, LISTENING, THINKING, SPEAKING
        )
    }
}

/**
 * Information about a condition field.
 */
data class FieldInfo(
    val displayName: String,
    val type: FieldType
)

/**
 * Types of field values for condition validation.
 */
enum class FieldType {
    STRING,
    NUMBER,
    BOOLEAN
}

/**
 * Action types that determine how the AI responds to a triggered rule.
 */
enum class RuleActionType(val displayName: String, val description: String) {
    INTERRUPT_AND_RESPOND(
        "Interrupt & Respond",
        "Stops current speech, sends context, triggers new response"
    ),
    APPEND_AND_RESPOND(
        "Append & Respond",
        "Adds context without interruption, triggers response"
    ),
    SILENT_UPDATE(
        "Silent Update",
        "Adds context silently, no response triggered"
    )
}

/**
 * An event rule that defines when and how to send context updates to the AI.
 */
data class EventRule(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val enabled: Boolean = true,
    val eventType: PersonEventType,
    val conditions: List<RuleCondition> = emptyList(),
    val actionType: RuleActionType,
    val template: String,
    val cooldownMs: Long = 5000L,
    val cooldownPerPerson: Boolean = false
) {
    companion object {
        val idleReminder = EventRule(
            id = "default-conversation-idle",
            name = "Check in after a conversation pause",
            eventType = PersonEventType.CONVERSATION_IDLE,
            actionType = RuleActionType.APPEND_AND_RESPOND,
            template = "There has been no user input for {idleSeconds} seconds.",
            cooldownMs = 90_000L
        )
        /**
         * Default rules that ship with the app.
         * 
         * Available template placeholders:
         * {personName}, {distance}, {isLooking}, {gazeDuration},
         * {trackAge}, {peopleCount}, {robotState}, {timestamp}
         */
        val defaultRules = listOf(
            EventRule(
                id = "default-greet-recognized",
                name = "Greet recognized person",
                eventType = PersonEventType.PERSON_RECOGNIZED,
                conditions = listOf(
                    RuleCondition("distance", ConditionOperator.LESS_THAN, "2.5")
                ),
                actionType = RuleActionType.APPEND_AND_RESPOND,
                template = "A person you know named {personName} has appeared at {distance} distance and is looking at you.",
                cooldownMs = 300_000L,
                cooldownPerPerson = true
            ),
            EventRule(
                id = "default-welcome-new",
                name = "Welcome new visitor",
                enabled = false, // Disabled by default to avoid spam
                eventType = PersonEventType.PERSON_APPEARED,
                conditions = emptyList(),
                actionType = RuleActionType.APPEND_AND_RESPOND,
                template = "A new person has entered your field of view. They are {distance} away.",
                cooldownMs = 10000L
            ),
            idleReminder
        )
    }
}

/**
 * Represents a detected event with associated human info.
 */
data class PersonEvent(
    val type: PersonEventType,
    val humanId: Int? = null,
    val timestamp: Long = System.currentTimeMillis(),
    // Only set for a continuing gaze, never for the initial looking event.
    val previousGazeDurationMs: Long? = null
)

/**
 * Result of a matched rule evaluation.
 */
data class MatchedRule(
    val rule: EventRule,
    val resolvedTemplate: String,
    val event: PersonEvent
)

