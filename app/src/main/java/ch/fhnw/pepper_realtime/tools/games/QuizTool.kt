package ch.fhnw.pepper_realtime.tools.games

import ch.fhnw.pepper_realtime.R
import ch.fhnw.pepper_realtime.tools.Tool
import ch.fhnw.pepper_realtime.tools.ToolContext
import ch.fhnw.pepper_realtime.ui.ChatActivity
import org.json.JSONArray
import org.json.JSONObject

/**
 * Tool for presenting quiz questions to users.
 * Shows a question with four multiple choice answers in a popup dialog.
 */
class QuizTool : Tool {

    override fun getName(): String = "present_quiz_question"

    override fun getDefinition(): JSONObject {
        return JSONObject().apply {
            put("type", "function")
            put("name", getName())
            put(
                "description",
                "ALWAYS call this tool whenever the user wants to play a quiz, trivia, or asks for a quiz question. " +
                    "Displays the question and four clickable multiple-choice answers on the tablet. " +
                    "Never ask quiz questions only in speech or chat — call this tool for EVERY single quiz question " +
                    "(including follow-up questions) and read the question aloud once it appears."
            )

            put("parameters", JSONObject().apply {
                put("type", "object")
                put("properties", JSONObject().apply {
                    put("question", JSONObject()
                        .put("type", "string")
                        .put("description", "The quiz question."))

                    put("options", JSONObject().apply {
                        put("type", "array")
                        put("items", JSONObject().put("type", "string"))
                        put("minItems", 4)
                        put("maxItems", 4)
                        put("description", "An array of exactly four string options for the answer.")
                    })

                    put("correct_answer", JSONObject()
                        .put("type", "string")
                        .put("description", "The correct answer from the options array."))
                })
                put("required", JSONArray().put("question").put("options").put("correct_answer"))
            })
        }
    }

    override fun execute(args: JSONObject, context: ToolContext): String {
        val question = args.optString("question", "")
        val optionsJson = args.optJSONArray("options")
        val correct = args.optString("correct_answer", "")

        if (question.isEmpty() || optionsJson == null || optionsJson.length() != 4) {
            return JSONObject().put("error", "Missing required parameters: question or 4 options").toString()
        }

        val opts = Array(4) { i -> optionsJson.getString(i) }

        if (context.hasUi()) {
            val activity = context.activity as? ChatActivity ?: return JSONObject().put("error", "No UI available").toString()
            context.toolHost.runOnUiThread {
                context.operation?.let { owner -> activity.viewModel.ownChatActivity("quiz", owner) { activity.viewModel.dismissQuiz() } }
                if (!activity.isFinishing) {
                    activity.viewModel.showQuiz(
                        question = question,
                        options = opts.toList(),
                        correctAnswer = correct
                    ) { q, selectedOption ->
                        val feedbackMessage = activity.getString(R.string.quiz_feedback_format, q, selectedOption)
                        context.sendAsyncUpdate(feedbackMessage, true)
                    }
                }
            }
        }

        return JSONObject()
            .put("status", "Quiz presented to user.")
            .toString()
    }

}
