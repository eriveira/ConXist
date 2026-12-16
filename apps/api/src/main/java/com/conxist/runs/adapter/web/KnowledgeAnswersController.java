package com.conxist.runs.adapter.web;

import java.util.List;
import com.conxist.runs.application.KnowledgeAnswers;
import com.conxist.runs.application.Tuga;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Answers on the Knowledge page (ADR 0070): a question, with the earlier questions and answers of the same
 * conversation for a follow-up. Nothing is kept.
 */
@RestController
@RequestMapping("/api/knowledge")
class KnowledgeAnswersController {

    private final KnowledgeAnswers answers;

    KnowledgeAnswersController(KnowledgeAnswers answers) {
        this.answers = answers;
    }

    @PostMapping("/ask")
    KnowledgeAnswers.KnowledgeAnswer ask(@Valid @RequestBody AskRequest request) {
        List<AskMessage> earlier = request.earlier() == null ? List.of() : request.earlier();
        return answers.ask(request.question(), earlier.stream()
                .map(message -> new Tuga.ChatMessage(message.fromPerson(), message.text())).toList());
    }

    /** @param earlier the conversation so far, oldest first: the person's questions and the answers */
    record AskRequest(@NotBlank @Size(max = 1_000) String question,
            @Size(max = KnowledgeAnswers.MAX_EARLIER * 2) List<@Valid @NotNull AskMessage> earlier) {

        @Override
        public String toString() {
            return "AskRequest[" + (question == null ? 0 : question.length()) + " characters, "
                    + (earlier == null ? 0 : earlier.size()) + " earlier]";
        }
    }

    record AskMessage(boolean fromPerson, @NotNull @Size(max = Tuga.MAX_TUGA_MESSAGE) String text) {

        @Override
        public String toString() {
            return "AskMessage[" + (text == null ? 0 : text.length()) + " characters]";
        }
    }
}
