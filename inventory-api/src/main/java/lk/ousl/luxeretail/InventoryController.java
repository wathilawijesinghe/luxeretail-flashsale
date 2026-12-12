package lk.ousl.luxeretail;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;

@RestController
@CrossOrigin(origins = "${FRONTEND_ORIGIN}")
@RequestMapping("/inventory")
public class InventoryController {
    private final DynamoDbClient db = DynamoDbClient.create();
    private final SecretsManagerClient secrets = SecretsManagerClient.create();
    private final String table = System.getenv("INVENTORY_TABLE");

    @GetMapping("/{sku}")
    public ResponseEntity<?> getStock(@PathVariable String sku) {
        var item = db.getItem(r -> r.tableName(table)
                .key(Map.of("sku", text(sku))).consistentRead(true)).item();
        if (item.isEmpty()) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(Map.of("sku", sku, "name", item.get("name").s(),
                "stock", Integer.parseInt(item.get("stock").n())));
    }

    // Small admin demonstration: token is fetched at runtime from Secrets Manager.
    @PutMapping("/{sku}")
    public ResponseEntity<?> setStock(@PathVariable String sku,
            @RequestHeader(value = "X-Admin-Token", defaultValue = "") String token,
            @RequestBody StockInput input) {
        String expected = secrets.getSecretValue(r -> r.secretId(System.getenv("ADMIN_SECRET"))).secretString();
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8)))
            return ResponseEntity.status(403).body(Map.of("error", "Admin access denied"));
        if (!validStock(input)) return ResponseEntity.badRequest().body(Map.of("error", "Name and non-negative stock required"));
        db.putItem(r -> r.tableName(table).item(Map.of("sku", text(sku),
            "name", text(input.name()), "stock", number(input.stock()))));
        return ResponseEntity.ok(Map.of("sku", sku, "stock", input.stock()));
    }

    static boolean validStock(StockInput input) {
        return input != null && input.name() != null && !input.name().isBlank() && input.stock() >= 0;
    }
    record StockInput(String name, int stock) {}
    static AttributeValue text(String s) { return AttributeValue.builder().s(s).build(); }
    static AttributeValue number(int n) { return AttributeValue.builder().n(Integer.toString(n)).build(); }
}
