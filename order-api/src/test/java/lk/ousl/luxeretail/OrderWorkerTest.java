package lk.ousl.luxeretail;

import org.junit.jupiter.api.*;
import java.util.Map;
import java.util.List;
import java.util.function.Consumer;
import com.amazonaws.services.lambda.runtime.*;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static lk.ousl.luxeretail.OrderController.*;

class OrderWorkerTest {
    DynamoDbClient db = mock(DynamoDbClient.class);
    Context context = mock(Context.class);
    OrderWorker worker;
    SQSEvent event;
    Map<String, AttributeValue> item = Map.of();
    TransactionCanceledException failure;
    boolean updateConflict;

    @BeforeEach
    void setup() {
        try (var d = mockStatic(DynamoDbClient.class)) {
            d.when(DynamoDbClient::create).thenReturn(db);
            worker = new OrderWorker();
        }

        when(context.getLogger()).thenReturn(mock(LambdaLogger.class));

        event = new SQSEvent();
        var message = new SQSEvent.SQSMessage();
        message.setBody("order-1");
        event.setRecords(List.of(message));

        doAnswer(i -> {
            Consumer<GetItemRequest.Builder> c = i.getArgument(0);
            c.accept(GetItemRequest.builder());
            return GetItemResponse.builder().item(item).build();
        }).when(db).getItem(any(Consumer.class));

        doAnswer(i -> {
            Consumer<TransactWriteItemsRequest.Builder> c = i.getArgument(0);
            c.accept(TransactWriteItemsRequest.builder());
            if (failure != null) throw failure;
            return TransactWriteItemsResponse.builder().build();
        }).when(db).transactWriteItems(any(Consumer.class));

        doAnswer(i -> {
            Consumer<UpdateItemRequest.Builder> c = i.getArgument(0);
            c.accept(UpdateItemRequest.builder());
            if (updateConflict) {
                throw ConditionalCheckFailedException.builder().build();
            }
            return UpdateItemResponse.builder().build();
        }).when(db).updateItem(any(Consumer.class));
    }

    void status(String status) {
        item = Map.of("status", text(status),
            "sku", text("BAG-01"), "quantity", number(2));
    }

    TransactionCanceledException cancel(String a, String b) {
        return TransactionCanceledException.builder()
            .cancellationReasons(List.of(
                CancellationReason.builder().code(a).build(),
                CancellationReason.builder().code(b).build()
            )).build();
    }

    @Test
    void confirmsPendingOrder() {
        status("PENDING");
        assertNull(worker.handleRequest(event, context));
        verify(db).transactWriteItems(any(Consumer.class));
    }

    @Test
    void skipsCompletedOrders() {
        worker.handleRequest(event, context);
        status("CONFIRMED");
        worker.handleRequest(event, context);
        verify(db, never()).transactWriteItems(any(Consumer.class));
    }

    @Test
    void rejectsInsufficientStock() {
        status("PENDING");
        failure = cancel("ConditionalCheckFailed", "None");
        worker.handleRequest(event, context);
        verify(db).updateItem(any(Consumer.class));

        updateConflict = true;
        worker.handleRequest(event, context);
    }

    @Test
    void handlesDuplicateAndRetry() {
        status("PENDING");
        failure = cancel("None", "ConditionalCheckFailed");
        assertNull(worker.handleRequest(event, context));

        failure = cancel("TransactionConflict", "None");
        assertThrows(TransactionCanceledException.class,
            () -> worker.handleRequest(event, context));
    }
}
