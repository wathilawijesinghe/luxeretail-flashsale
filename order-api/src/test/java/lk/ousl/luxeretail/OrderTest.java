package lk.ousl.luxeretail;

import org.junit.jupiter.api.*;
import java.util.Map;
import java.util.function.Consumer;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static lk.ousl.luxeretail.OrderController.*;

class OrderTest {
    DynamoDbClient db = mock(DynamoDbClient.class);
    SqsClient queue = mock(SqsClient.class);
    OrderController api;
    Map<String, AttributeValue> item = Map.of();
    boolean duplicate;

    @BeforeEach
    void setup() {
        try (var d = mockStatic(DynamoDbClient.class);
             var q = mockStatic(SqsClient.class)) {
            d.when(DynamoDbClient::create).thenReturn(db);
            q.when(SqsClient::create).thenReturn(queue);
            api = new OrderController();
        }

        doAnswer(i -> {
            Consumer<GetItemRequest.Builder> c = i.getArgument(0);
            c.accept(GetItemRequest.builder());
            return GetItemResponse.builder().item(item).build();
        }).when(db).getItem(any(Consumer.class));

        doAnswer(i -> {
            Consumer<PutItemRequest.Builder> c = i.getArgument(0);
            c.accept(PutItemRequest.builder());
            if (duplicate) throw ConditionalCheckFailedException.builder().build();
            return PutItemResponse.builder().build();
        }).when(db).putItem(any(Consumer.class));

        doAnswer(i -> {
            Consumer<SendMessageRequest.Builder> c = i.getArgument(0);
            var b = SendMessageRequest.builder();
            c.accept(b);
            assertEquals("order-1", b.build().messageBody());
            return SendMessageResponse.builder().build();
        }).when(queue).sendMessage(any(Consumer.class));
    }

    void status(String status) {
        item = Map.of("sku", text("BAG-01"),
            "quantity", number(2), "status", text(status));
    }

    @Test
    void validatesOrders() {
        assertTrue(validOrder(new OrderInput("order-1", "BAG-01", 2)));
        assertFalse(validOrder(null));
        assertFalse(validOrder(new OrderInput(null, "BAG-01", 2)));
        assertFalse(validOrder(new OrderInput("", "BAG-01", 2)));
        assertFalse(validOrder(new OrderInput("order-1", null, 2)));
        assertFalse(validOrder(new OrderInput("order-1", "", 2)));
        assertFalse(validOrder(new OrderInput("order-1", "BAG-01", 0)));
        assertFalse(validOrder(new OrderInput("order-1", "BAG-01", 11)));
    }

    @Test
    void createsAndReadsOrder() {
        status("PENDING");
        assertEquals(202, api.create(new OrderInput("order-1", "BAG-01", 2))
            .getStatusCode().value());
        assertEquals(200, api.get("order-1").getStatusCode().value());

        duplicate = true;
        status("CONFIRMED");

        assertEquals(202, api.create(new OrderInput("order-1", "BAG-01", 2))
            .getStatusCode().value());

        verify(queue, times(1)).sendMessage(any(Consumer.class));
    }

    @Test
    void handlesInvalidRequests() {
        assertEquals(404, api.get("unknown").getStatusCode().value());
        assertEquals(400, api.create(new OrderInput("order-1", "BAG-01", 0))
            .getStatusCode().value());

        status("PENDING");
        duplicate = true;

        assertEquals(409, api.create(new OrderInput("order-1", "BAG-02", 2))
            .getStatusCode().value());
        assertEquals(409, api.create(new OrderInput("order-1", "BAG-01", 3))
            .getStatusCode().value());
    }
}
