package io.github.pirut.biblestudy.client;

import io.github.pirut.biblestudy.core.Passage;
import java.util.List;
import java.util.function.BooleanSupplier;

/** Readings the reader walks through in order: a plan's day or a study session. */
record Assignment(String label, List<Passage> passages, BooleanSupplier done, Runnable complete) {}
