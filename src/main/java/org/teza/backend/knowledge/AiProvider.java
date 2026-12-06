package org.teza.backend.knowledge;

import java.util.List;

/** The replaceable external AI boundary. No persistence or retries here. */
interface AiProvider {
    void checkConfigured();
    String model();
    String embeddingModel();
    AiDtos.Proposal propose(String question, String preparedText);
    List<double[]> embed(List<String> texts);
}
