package lk.ousl.luxeretail;

import org.junit.jupiter.api.*;
import java.util.Map;
import java.util.function.Consumer;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import software.amazon.awssdk.services.secretsmanager.model.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InventoryTest {
    DynamoDbClient db = mock(DynamoDbClient.class);
    SecretsManagerClient secrets = mock(SecretsManagerClient.class);
    InventoryController api;

    @BeforeEach
    void setup() {
        try (var d = mockStatic(DynamoDbClient.class);
             var s = mockStatic(SecretsManagerClient.class)) {
            d.when(DynamoDbClient::create).thenReturn(db);
            s.when(SecretsManagerClient::create).thenReturn(secrets);
            api = new InventoryController();
        }
    }

    @Test
    void validatesStock() {
        assertTrue(InventoryController.validStock(
            new InventoryController.StockInput("Bag", 10)));
        assertFalse(InventoryController.validStock(
            new InventoryController.StockInput("Bag", -1)));
        assertFalse(InventoryController.validStock(
            new InventoryController.StockInput("", 10)));
        assertFalse(InventoryController.validStock(
            new InventoryController.StockInput(null, 10)));
        assertFalse(InventoryController.validStock(null));
    }

    @Test
    void readsStock() {
        doAnswer(i -> {
            Consumer<GetItemRequest.Builder> c = i.getArgument(0);
            c.accept(GetItemRequest.builder());
            return GetItemResponse.builder().item(Map.of(
                "name", InventoryController.text("Bag"),
                "stock", InventoryController.number(10)
            )).build();
        }).when(db).getItem(any(Consumer.class));

        assertEquals(200, api.getStock("BAG-01").getStatusCode().value());
    }

    @Test
    void productNotFound() {
        when(db.getItem(any(Consumer.class)))
            .thenReturn(GetItemResponse.builder().build());

        assertEquals(404, api.getStock("UNKNOWN").getStatusCode().value());
    }

    @Test
    void adminAccess() {
        doAnswer(i -> {
            Consumer<GetSecretValueRequest.Builder> c = i.getArgument(0);
            c.accept(GetSecretValueRequest.builder());
            return GetSecretValueResponse.builder()
                .secretString("test-token").build();
        }).when(secrets).getSecretValue(any(Consumer.class));

        doAnswer(i -> {
            Consumer<PutItemRequest.Builder> c = i.getArgument(0);
            var b = PutItemRequest.builder();
            c.accept(b);
            assertEquals("10", b.build().item().get("stock").n());
            return PutItemResponse.builder().build();
        }).when(db).putItem(any(Consumer.class));

        var stock = new InventoryController.StockInput("Bag", 10);

        assertEquals(403, api.setStock("BAG-01", "wrong", stock)
            .getStatusCode().value());

        assertEquals(400, api.setStock("BAG-01", "test-token",
            new InventoryController.StockInput("", -1))
            .getStatusCode().value());

        assertEquals(200, api.setStock("BAG-01", "test-token", stock)
            .getStatusCode().value());
    }
}
