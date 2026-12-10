package ch.fhnw.pepper_realtime.service

import android.util.Log
import ch.fhnw.pepper_realtime.data.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Engine for evaluating event rules and generating context updates.
 * Handles condition checking, cooldown management, and placeholder replacement.
 */
@Singleton
class EventRuleEngine @Inject constructor() {

    companion object {
        private const val TAG = "EventRuleEngine"
    }

    /**
     * Listener for matched rules that should trigger actions.
     */
    interface RuleMatchListener {
        fun onRuleMatched(matchedRule: MatchedRule)
    }

    /**
     * Provider for robot state information.
     * Returns current state as string: IDLE, LISTENING, THINKING, SPEAKING
     */
    interface RobotStateProvider {
        fun getCurrentState(): String
    }

    @Volatile private var rules: List<EventRule> = emptyList()
    private val lastTriggerTimes = mutableMapOf<String, Long>() // ruleId -> lastTriggerTime
    private var listener: RuleMatchListener? = null
    private var robotStateProvider: RobotStateProvider? = null

    /**
     * Set the robot state provider for condition checks.
     */
    fun setRobotStateProvider(provider: RobotStateProvider?) {
        this.robotStateProvider = provider
    }

    /**
     * Set the listener for matched rules.
     */
    fun setListener(listener: RuleMatchListener?) {
        this.listener = listener
    }

    /**
     * Load rules from persistence.
     */
    fun loadRules(rulesList: List<EventRule>) {
        this.rules = rulesList
        Log.i(TAG, "Loaded ${rules.size} rules")
    }

    /**
     * Get all currently loaded rules.
     */
    fun getRules(): List<EventRule> = rules

    /**
     * Update a single rule (for enable/disable toggle).
     */
    @Synchronized fun updateRule(updatedRule: EventRule) {
        val previous = rules.firstOrNull { it.id == updatedRule.id }
        rules = rules.map { if (it.id == updatedRule.id) updatedRule else it }
        if (previous != null && previous.cooldownPerPerson != updatedRule.cooldownPerPerson) {
            clearRuleCooldowns(updatedRule.id)
        }
    }

    /**
     * Add a new rule.
     */
    fun addRule(rule: EventRule) {
        rules = rules + rule
    }

    /**
     * Remove a rule by ID.
     */
    @Synchronized fun removeRule(ruleId: String) {
        rules = rules.filter { it.id != ruleId }
        clearRuleCooldowns(ruleId)
    }

    private fun clearRuleCooldowns(ruleId: String) {
        val prefix = "$ruleId:"
        val iter = lastTriggerTimes.keys.iterator()
        while (iter.hasNext()) {
            val key = iter.next()
            if (key == ruleId || key.startsWith(prefix)) {
                iter.remove()
            }
        }
    }

    private fun cooldownKey(rule: EventRule, humanInfo: PerceptionData.HumanInfo?): String {
        if (!rule.cooldownPerPerson) return rule.id
        val name = humanInfo?.recognizedName?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals("Unknown", ignoreCase = true) }
        if (name != null) return "${rule.id}:person:${name.lowercase(Locale.ROOT)}"
        val trackId = humanInfo?.trackId
        return if (trackId != null) "${rule.id}:track:$trackId" else rule.id
    }

    /**
     * Evaluate an event against all enabled rules.
     * Returns the first matching rule (first-match-wins), or null if none match.
     */
    fun evaluate(
        event: PersonEvent,
        humanInfo: PerceptionData.HumanInfo,
        allHumans: List<PerceptionData.HumanInfo>
    ): MatchedRule? = evaluate(event, humanInfo, allHumans.size, null)

    fun evaluateIdle(quietMs: Long): MatchedRule? =
        evaluate(PersonEvent(PersonEventType.CONVERSATION_IDLE), null, 0, quietMs)

    fun hasGazeThresholdCrossing(previousMs: Long, currentMs: Long): Boolean =
        rules.any { it.enabled && it.eventType == PersonEventType.PERSON_LOOKING &&
            crossesGazeThreshold(it, previousMs, currentMs) }

    private fun crossesGazeThreshold(rule: EventRule, previousMs: Long, currentMs: Long): Boolean {
        // Only evaluate the rising edge, including for rules with a bounded duration range.
        var newlyMatched = false
        for (condition in rule.conditions) {
            if (!condition.field.equals("gazeDuration", ignoreCase = true)) continue
            if (!matchesValue(condition, currentMs.toString())) return false
            if (!matchesValue(condition, previousMs.toString())) newlyMatched = true
        }
        return newlyMatched
    }

    @Synchronized
    private fun evaluate(event: PersonEvent, humanInfo: PerceptionData.HumanInfo?, peopleCount: Int, quietMs: Long?): MatchedRule? {
        val now = System.currentTimeMillis()

        for (rule in rules) {
            // Skip disabled rules
            if (!rule.enabled) continue

            // Check event type match
            if (rule.eventType != event.type) continue
            if (event.previousGazeDurationMs != null && (humanInfo == null ||
                    !crossesGazeThreshold(rule, event.previousGazeDurationMs, humanInfo.gazeDurationMs))) continue
            if (quietMs != null && quietMs < rule.cooldownMs.coerceAtLeast(1000L)) continue

            // Check cooldown (globally per rule or per recognized person)
            val key = cooldownKey(rule, humanInfo)
            val lastTrigger = lastTriggerTimes[key] ?: 0L
            if (quietMs == null && now - lastTrigger < rule.cooldownMs) {
                Log.d(TAG, "Rule '${rule.name}' on cooldown for '$key' (${now - lastTrigger}ms < ${rule.cooldownMs}ms)")
                continue
            }

            // Check all conditions
            if (!checkConditions(rule, humanInfo, peopleCount)) {
                Log.d(TAG, "Rule '${rule.name}' conditions not met")
                continue
            }

            // Rule matched!
            val resolvedTemplate = if (humanInfo == null) replaceCommonPlaceholders(rule.template)
                .replace("{idleSeconds}", (requireNotNull(quietMs) / 1000L).toString())
                else replacePlaceholders(rule.template, humanInfo, peopleCount)
            lastTriggerTimes[key] = now

            Log.i(TAG, "Rule '${rule.name}' matched! Template: $resolvedTemplate")

            val matchedRule = MatchedRule(rule, resolvedTemplate, event)
            
            // Notify listener
            listener?.onRuleMatched(matchedRule)
            
            return matchedRule
        }

        return null
    }

    /**
     * Check if all conditions of a rule are met (AND-linked).
     */
    private fun checkConditions(
        rule: EventRule,
        humanInfo: PerceptionData.HumanInfo?,
        peopleCount: Int
    ): Boolean {
        if (rule.conditions.isEmpty()) return true

        for (condition in rule.conditions) {
            if (!checkCondition(condition, humanInfo, peopleCount)) {
                return false
            }
        }
        return true
    }

    /**
     * Check a single condition against the human info.
     */
    private fun checkCondition(
        condition: RuleCondition,
        humanInfo: PerceptionData.HumanInfo?,
        peopleCount: Int
    ): Boolean {
        val fieldValue = if (humanInfo != null) getFieldValue(condition.field, humanInfo, peopleCount)
            else if (condition.field.equals("robotState", ignoreCase = true)) robotStateProvider?.getCurrentState() ?: "UNKNOWN"
            else return false

        return matchesValue(condition, fieldValue)
    }

    private fun matchesValue(condition: RuleCondition, fieldValue: String): Boolean {
        return try {
            when (condition.operator) {
                ConditionOperator.EQUALS, ConditionOperator.NOT_EQUALS -> {
                    val type = RuleCondition.availableFields.entries.firstOrNull {
                        it.key.equals(condition.field, ignoreCase = true)
                    }?.value?.type
                    val equal = if (type == FieldType.NUMBER) {
                        val actual = fieldValue.toBigDecimalOrNull() ?: return false
                        val expected = condition.value.toBigDecimalOrNull() ?: return false
                        actual.compareTo(expected) == 0
                    } else fieldValue.equals(condition.value, ignoreCase = true)
                    if (condition.operator == ConditionOperator.EQUALS) equal else !equal
                }
                ConditionOperator.GREATER_THAN -> {
                    val numField = fieldValue.toDoubleOrNull() ?: return false
                    val numValue = condition.value.toDoubleOrNull() ?: return false
                    numField > numValue
                }
                ConditionOperator.LESS_THAN -> {
                    val numField = fieldValue.toDoubleOrNull() ?: return false
                    val numValue = condition.value.toDoubleOrNull() ?: return false
                    numField < numValue
                }
                ConditionOperator.CONTAINS -> {
                    fieldValue.contains(condition.value, ignoreCase = true)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Condition check failed for ${condition.field}: ${e.message}")
            false
        }
    }

    /**
     * Get the value of a field from HumanInfo as a string.
     * Note: Uses head-based perception data. Age, gender, emotion, engagement, smile not available.
     */
    private fun getFieldValue(
        field: String,
        humanInfo: PerceptionData.HumanInfo,
        peopleCount: Int
    ): String {
        return when (field.lowercase()) {
            "personname" -> humanInfo.recognizedName ?: ""
            "distance" -> if (humanInfo.distanceMeters > 0) humanInfo.distanceMeters.toString() else ""
            "peoplecount" -> peopleCount.toString()
            "islooking" -> humanInfo.lookingAtRobot.toString()
            "gazeduration" -> humanInfo.gazeDurationMs.toString()
            "trackage" -> humanInfo.trackAgeMs.toString()
            "robotstate" -> robotStateProvider?.getCurrentState() ?: "UNKNOWN"
            else -> ""
        }
    }

    /**
     * Replace placeholders in a template with actual values.
     * Note: Uses head-based perception data. Age, gender, emotion, etc. placeholders will show defaults.
     */
    fun replacePlaceholders(
        template: String,
        humanInfo: PerceptionData.HumanInfo,
        peopleCount: Int
    ): String {
        var result = template

        // Person-related placeholders (head-based perception)
        result = result.replace("{personName}", humanInfo.recognizedName ?: "Unknown")
        result = result.replace("{trackId}", humanInfo.trackId.toString())
        result = result.replace("{distance}", humanInfo.getDistanceString())
        result = result.replace("{isLooking}", humanInfo.lookingAtRobot.toString())
        result = result.replace("{gazeDuration}", "${humanInfo.gazeDurationMs / 1000}s")
        result = result.replace("{trackAge}", "${humanInfo.trackAgeMs / 1000}s")
        result = result.replace("{peopleCount}", peopleCount.toString())

        return replaceCommonPlaceholders(result)
    }

    private fun replaceCommonPlaceholders(template: String): String {
        var result = template.replace("{robotState}", robotStateProvider?.getCurrentState() ?: "unknown")

        // Timestamp
        val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        result = result.replace("{timestamp}", timeFormat.format(Date()))

        return result
    }

    /**
     * Reset cooldowns for all rules (e.g., after app restart).
     */
    @Synchronized fun resetCooldowns() {
        lastTriggerTimes.clear()
        Log.i(TAG, "All rule cooldowns reset")
    }
}

