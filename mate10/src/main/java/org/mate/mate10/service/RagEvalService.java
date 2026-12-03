package org.mate.mate10.service;

import org.mate.mate10.dto.eval.EvalReport;

import java.io.IOException;
import java.util.function.BiConsumer;

public interface RagEvalService {

    EvalReport run() throws IOException;

    EvalReport run(BiConsumer<Integer, Integer> onProgress) throws IOException;

    int caseCount() throws IOException;
}