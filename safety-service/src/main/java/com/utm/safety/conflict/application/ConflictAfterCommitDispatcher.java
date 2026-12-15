package com.utm.safety.conflict.application;

import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class ConflictAfterCommitDispatcher {

    private ConflictAfterCommitDispatcher() {
    }

    static void runAfterCommit(Runnable action) {
        if (action == null) {
            return;
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    dispatchOnCleanVirtualThread(action);
                }
            });
        } else {
            action.run();
        }
    }

    private static void dispatchOnCleanVirtualThread(Runnable action) {
        SecurityContext callerContext = SecurityContextHolder.getContext();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            CompletableFuture.runAsync(() -> {
                try {
                    if (callerContext != null) {
                        SecurityContextHolder.setContext(callerContext);
                    } else {
                        SecurityContextHolder.clearContext();
                    }
                    action.run();
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }, executor).join();
        }
    }
}
