package io.github.pirut.chunks3.client;

import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AppleMeshTransfersTest {
    @Test void aColumnCannotPublishOrReleaseItsSourceBeforeEveryBatchCompletes() {
        var receipt = new AppleMeshTransfers.Receipt();
        var first = new CompletableFuture<Void>();
        var second = new CompletableFuture<Void>();
        assertTrue(receipt.ready());
        receipt.record(first);
        receipt.record(first);
        receipt.record(second);
        second.complete(null);
        assertFalse(receipt.ready());
        first.complete(null);
        assertTrue(receipt.ready());
        assertFalse(receipt.failed());
    }

    @Test void anEarlyFailedSliceIsRetainedAcrossLaterSuccessfulBatches() {
        var receipt = new AppleMeshTransfers.Receipt();
        receipt.record(CompletableFuture.failedFuture(new IllegalStateException()));
        var later = new CompletableFuture<Void>();
        receipt.record(later);
        assertFalse(receipt.ready());
        later.complete(null);
        assertTrue(receipt.ready());
        assertTrue(receipt.failed());
    }
}
