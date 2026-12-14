package de.dataport.argus.domain.model

object InspectionValidation {
    fun sectionWarnings(
        questions: List<Question>,
        answers: Map<String, Map<String, String>>,
        questionIdsWithMedia: Set<String>
    ): List<String> = buildList {
        questions.forEach { question ->
            val fields = answers[question.id].orEmpty()
            val answer = fields["answer"].orEmpty()
            val actualFinding = fields["finding"].orEmpty()
            val reason = fields["reason"].orEmpty()
            val evidence = fields["evidence"].orEmpty()
            val serious = fields["assessment"] == "Erhebliche Abweichung"
            if (question.required && answer.isBlank()) add("${question.id}: Pflichtantwort fehlt.")
            if (answer == "Abweichung" && actualFinding.isBlank()) {
                add("${question.id}: Abweichung ohne Feststellung.")
            }
            if (answer == "Nicht prüfbar" && reason.isBlank() && actualFinding.isBlank()) {
                add("${question.id}: Begründung für „Nicht prüfbar“ fehlt.")
            }
            if (serious && evidence.isBlank() && actualFinding.isBlank() && question.id !in questionIdsWithMedia) {
                add("${question.id}: Erhebliche Feststellung ohne Medien, Nachweis oder Begründung.")
            }
        }
    }
}
