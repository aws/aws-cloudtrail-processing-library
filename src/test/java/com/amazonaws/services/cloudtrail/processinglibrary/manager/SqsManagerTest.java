package com.amazonaws.services.cloudtrail.processinglibrary.manager;

import com.amazonaws.services.cloudtrail.processinglibrary.configuration.ClientConfiguration;
import com.amazonaws.services.cloudtrail.processinglibrary.exceptions.ProcessingLibraryException;
import com.amazonaws.services.cloudtrail.processinglibrary.interfaces.ProgressReporter;
import com.amazonaws.services.cloudtrail.processinglibrary.progress.BasicPollQueueInfo;
import com.amazonaws.services.cloudtrail.processinglibrary.progress.ProgressStatus;
import org.junit.Test;
import software.amazon.awssdk.auth.credentials.AnonymousCredentialsProvider;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageResponse;
import software.amazon.awssdk.services.sqs.model.SqsException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;

public class SqsManagerTest {
    @Test
    public void reportsTheNumberOfReceivedMessages() {
        List<Message> messages = Arrays.asList(Message.builder().messageId("first").build(),
                Message.builder().messageId("second").build());
        checkPoll(() -> ReceiveMessageResponse.builder().messages(messages).build(), messages, true);
    }

    @Test
    public void emptyPollSucceedsWithZeroMessages() {
        checkPoll(() -> ReceiveMessageResponse.builder().build(), Collections.emptyList(), true);
    }

    @Test
    public void failedPollReportsZeroMessagesAndTheError() {
        checkPoll(() -> {
            throw SqsException.builder().message("poll failed").build();
        }, Collections.emptyList(), false);
    }

    private void checkPoll(Supplier<ReceiveMessageResponse> receive, List<Message> expected, boolean success) {
        SqsClient sqs = new SqsClient() {
            @Override
            public ReceiveMessageResponse receiveMessage(ReceiveMessageRequest request) {
                return receive.get();
            }

            @Override
            public String serviceName() {
                return "sqs";
            }

            @Override
            public void close() { }
        };
        List<ProcessingLibraryException> errors = new ArrayList<>();
        List<BasicPollQueueInfo> completed = new ArrayList<>();
        ProgressReporter reporter = new ProgressReporter() {
            @Override
            public Object reportStart(ProgressStatus status) {
                BasicPollQueueInfo info = (BasicPollQueueInfo) status.getProgressInfo();
                assertEquals(0, info.getSuccessPolledMessageCount());
                assertFalse(info.isSuccess());
                return info;
            }

            @Override
            public void reportEnd(ProgressStatus status, Object started) {
                assertSame(started, status.getProgressInfo());
                completed.add((BasicPollQueueInfo) status.getProgressInfo());
            }
        };
        ClientConfiguration config = new ClientConfiguration("queue", AnonymousCredentialsProvider.create());
        SqsManager manager = new SqsManager(sqs, config, errors::add, reporter, message -> null);
        assertEquals(expected, manager.pollQueue());
        assertEquals(1, completed.size());
        assertEquals(expected.size(), completed.get(0).getSuccessPolledMessageCount());
        assertEquals(success, completed.get(0).isSuccess());
        assertEquals(success ? 0 : 1, errors.size());
    }
}
