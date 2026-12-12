package com.commerce.dataagent.controller;

import com.commerce.dataagent.domain.dto.business.CatalogRequest;
import com.commerce.dataagent.domain.dto.business.StockAdjustment;
import com.commerce.dataagent.service.business.CatalogService;
import com.commerce.dataagent.service.business.InventoryService;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/business")
public class BusinessController {
    private final CatalogService catalog;
    private final InventoryService inventory;
    public BusinessController(CatalogService catalog, InventoryService inventory) { this.catalog=catalog; this.inventory=inventory; }
    @GetMapping public Map<String,Object> list() { return catalog.list(); }
    @PostMapping("/categories") public Map<String,Long> category(@RequestBody CatalogRequest r) { return Map.of("id",catalog.saveCategory(null,r)); }
    @PutMapping("/categories/{id}") public Map<String,Long> category(@PathVariable long id,@RequestBody CatalogRequest r) { return Map.of("id",catalog.saveCategory(id,r)); }
    @PostMapping("/products") public Map<String,Long> product(@RequestBody CatalogRequest r) { return Map.of("id",catalog.saveProduct(null,r)); }
    @PutMapping("/products/{id}") public Map<String,Long> product(@PathVariable long id,@RequestBody CatalogRequest r) { return Map.of("id",catalog.saveProduct(id,r)); }
    @PostMapping("/skus") public Map<String,Long> sku(@RequestBody CatalogRequest r) { return Map.of("id",catalog.saveSku(null,r)); }
    @PutMapping("/skus/{id}") public Map<String,Long> sku(@PathVariable long id,@RequestBody CatalogRequest r) { return Map.of("id",catalog.saveSku(id,r)); }
    @GetMapping("/skus/{id}/movements") public List<Map<String,Object>> movements(@PathVariable long id,@RequestParam(defaultValue="0") long after) { return catalog.movements(id,after); }
    @PostMapping("/skus/{id}/adjust") public Map<String,String> adjust(@PathVariable long id,@RequestBody StockAdjustment r) {
        if (r==null) { throw com.commerce.dataagent.exception.OrderFailure.invalid("请填写库存调整。"); }
        inventory.adjust(id,r.getQuantity(),r.getReason(),r.getRemark(),r.getKey()); return Map.of("status","ADJUSTED");
    }
}
