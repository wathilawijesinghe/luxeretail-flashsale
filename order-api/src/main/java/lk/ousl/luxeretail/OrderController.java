package lk.ousl.luxeretail;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;
import software.amazon.awssdk.services.sqs.SqsClient;

@RestController
@CrossOrigin(origins = "${FRONTEND_ORIGIN}")
@RequestMapping("/orders")
public class OrderController {
    private final DynamoDbClient db = DynamoDbClient.create();
    private final SqsClient queue = SqsClient.create();
    private final String table = System.getenv("ORDER_TABLE");

    @PostMapping
    public ResponseEntity<?> create(@RequestBody OrderInput input) {
        if (!validOrder(input)) return ResponseEntity.badRequest().body(Map.of("error", "Invalid order ID, SKU or quantity (1-10)"));
        try {
            db.putItem(r -> r.tableName(table)
                .item(Map.of("orderId", text(input.orderId()), "sku", text(input.sku()),
                    "quantity", number(input.quantity()), "status", text("PENDING")))
                .conditionExpression("attribute_not_exists(orderId)"));
        } catch (ConditionalCheckFailedException ignored) {
            // A retry with an existing ID must not create another order.
        }
        var item = find(input.orderId());
        if (!item.get("sku").s().equals(input.sku()) || Integer.parseInt(item.get("quantity").n()) != input.quantity())
            return ResponseEntity.status(409).body(Map.of("error", "Order ID already used for different details"));
        if ("PENDING".equals(item.get("status").s())) {
            // If sending fails, return an error; retry the same order ID to enqueue again.
            queue.sendMessage(r -> r.queueUrl(System.getenv("ORDER_QUEUE_URL")).messageBody(input.orderId()));
        }
        return ResponseEntity.accepted().body(Map.of("orderId", input.orderId(), "status", item.get("status").s()));
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> get(@PathVariable String id) {
        var item = find(id);
        if (item.isEmpty()) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(Map.of("orderId", id, "sku", item.get("sku").s(),
            "quantity", Integer.parseInt(item.get("quantity").n()), "status", item.get("status").s()));
    }

    private Map<String, AttributeValue> find(String id) {
        return db.getItem(r -> r.tableName(table).key(Map.of("orderId", text(id))).consistentRead(true)).item();
    }
    static boolean validOrder(OrderInput i) {
        return i != null && i.orderId() != null && i.orderId().matches("[A-Za-z0-9-]{1,64}")
            && i.sku() != null && i.sku().matches("[A-Za-z0-9-]{1,64}") && i.quantity() >= 1 && i.quantity() <= 10;
    }
    record OrderInput(String orderId, String sku, int quantity) {}
    static AttributeValue text(String s) { return AttributeValue.builder().s(s).build(); }
    static AttributeValue number(int n) { return AttributeValue.builder().n(Integer.toString(n)).build(); }
}
