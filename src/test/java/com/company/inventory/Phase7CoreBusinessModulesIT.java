package com.company.inventory;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.identity.application.PlatformProvisioningPort;
import com.company.inventory.testing.PostgresIntegrationTest;
import com.company.inventory.testing.TestAuthNotificationConfig;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end PostgreSQL + MockMvc verification suite for Phase 7 core business modules:
 * Tenant settings & inventory policies, Product Catalog (categories, UoMs, products, variants,
 * attributes, tracking configuration, images), Customer Management (search/filter, updates,
 * addresses, contacts, portal access), and Supplier Management (suppliers, contacts, supplier products).
 */
@PostgresIntegrationTest
@Import(TestAuthNotificationConfig.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class Phase7CoreBusinessModulesIT {

    private static final String STRONG_PASS = "StrongPass!2026";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private PlatformProvisioningPort platformProvisioningPort;

    private UUID companyAId;
    private UUID companyBId;
    private String ownerAToken;
    private String ownerBToken;
    private String salesAToken;
    private String managerAToken;

    @BeforeAll
    void setUpCompaniesAndActors() throws Exception {
        String suffix = shortRand();
        String superAdminEmail = "p7-super-" + suffix + "@platform.et";
        platformProvisioningPort.provisionSuperAdmin("Phase7 SuperAdmin", superAdminEmail, STRONG_PASS);
        String superToken = loginInternal(superAdminEmail, STRONG_PASS, null);

        companyAId = createCompany(superToken, "P7A-" + suffix, "Abyssinia Retail PLC");
        companyBId = createCompany(superToken, "P7B-" + suffix, "Rift Valley Wholesale");

        UUID ownerRoleId = roleId("COMPANY_OWNER");
        UUID salesRoleId = roleId("SALES_STAFF_CASHIER");
        UUID managerRoleId = roleId("BRANCH_WAREHOUSE_MANAGER");

        String ownerAEmail = "p7-owner-a-" + suffix + "@abyssinia.et";
        String ownerBEmail = "p7-owner-b-" + suffix + "@rift.et";
        String salesAEmail = "p7-sales-a-" + suffix + "@abyssinia.et";
        String managerAEmail = "p7-mgr-a-" + suffix + "@abyssinia.et";

        provisionUserWithMembership(companyAId, "Owner A", ownerAEmail, STRONG_PASS, ownerRoleId);
        provisionUserWithMembership(companyBId, "Owner B", ownerBEmail, STRONG_PASS, ownerRoleId);
        provisionUserWithMembership(companyAId, "Sales A", salesAEmail, STRONG_PASS, salesRoleId);
        provisionUserWithMembership(companyAId, "Manager A", managerAEmail, STRONG_PASS, managerRoleId);

        ownerAToken = loginInternal(ownerAEmail, STRONG_PASS, companyAId);
        ownerBToken = loginInternal(ownerBEmail, STRONG_PASS, companyBId);
        salesAToken = loginInternal(salesAEmail, STRONG_PASS, companyAId);
        managerAToken = loginInternal(managerAEmail, STRONG_PASS, companyAId);
    }

    @Test
    void tenantProfileSettingsAndInventoryPolicyRespectValidationAuditAndIsolation() throws Exception {
        mockMvc.perform(get(ApiPaths.COMPANIES_BASE + "/current")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(companyAId.toString()))
                .andExpect(jsonPath("$.data.defaultCurrency").value("ETB"));

        // Reject unsupported currency
        mockMvc.perform(patch(ApiPaths.COMPANIES_BASE + "/current")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("defaultCurrency", "USD"))))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errors[0].code").value("UNSUPPORTED_CURRENCY"));

        mockMvc.perform(patch(ApiPaths.COMPANIES_BASE + "/current")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "legalName", "Abyssinia Retail Trading PLC",
                                "defaultCurrency", "ETB",
                                "defaultLanguage", "am"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.legalName").value("Abyssinia Retail Trading PLC"))
                .andExpect(jsonPath("$.data.defaultLanguage").value("am"));

        // Sensitive settings are rejected
        mockMvc.perform(put(ApiPaths.COMPANIES_BASE + "/current/settings")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "settingCategory", "INTEGRATION",
                                "settingKey", "WEBHOOK_API_KEY",
                                "settingValue", "super-secret-value"
                        ))))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errors[0].code").value("SENSITIVE_SETTING_NOT_ALLOWED"));

        // Upsert, list, and isolate by tenant
        mockMvc.perform(put(ApiPaths.COMPANIES_BASE + "/current/settings")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "settingCategory", "pos",
                                "settingKey", "receipt_footer",
                                "settingValue", "Thank you for shopping with us",
                                "description", "POS thermal receipt footer"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.settingCategory").value("POS"))
                .andExpect(jsonPath("$.data.settingKey").value("RECEIPT_FOOTER"));

        mockMvc.perform(get(ApiPaths.COMPANIES_BASE + "/current/settings")
                        .param("category", "POS")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].settingValue").value("Thank you for shopping with us"));

        mockMvc.perform(get(ApiPaths.COMPANIES_BASE + "/current/settings")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerBToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)));

        mockMvc.perform(delete(ApiPaths.COMPANIES_BASE + "/current/settings/POS/RECEIPT_FOOTER")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk());

        // Inventory policy default + update
        mockMvc.perform(get(ApiPaths.COMPANIES_BASE + "/current/inventory-policy")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.onlineReservationDurationMinutes").value(30))
                .andExpect(jsonPath("$.data.defaultReservationPolicy").value("FULL_QUANTITY_REQUIRED"));

        mockMvc.perform(put(ApiPaths.COMPANIES_BASE + "/current/inventory-policy")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "onlineReservationDurationMinutes", 45,
                                "reservationExpiryConditions", "Release unpaid portal orders after 45 minutes",
                                "defaultReservationPolicy", "ONLINE_TIMED_EXPIRY",
                                "staffOrderAutoExpire", false
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.onlineReservationDurationMinutes").value(45))
                .andExpect(jsonPath("$.data.defaultReservationPolicy").value("ONLINE_TIMED_EXPIRY"));
    }

    @Test
    void catalogLifecycleEnforcesHierarchyRulesTrackingCompatibilityMonetaryPrecisionAndRbac() throws Exception {
        String s = shortRand();

        // 1. Categories: root + child, duplicate rejection, cycle rejection, active-child deactivation block
        UUID rootCatId = createCategory(ownerAToken, null, "Beverages-" + s);
        UUID childCatId = createCategory(ownerAToken, rootCatId, "Coffee-" + s);

        mockMvc.perform(post(ApiPaths.CATEGORIES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("parentCategoryId", rootCatId, "categoryName", "coffee-" + s))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("DUPLICATE_CATEGORY_NAME"));

        mockMvc.perform(patch(ApiPaths.CATEGORIES_BASE + "/" + rootCatId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("parentCategoryId", childCatId))))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errors[0].code").value("CATEGORY_CYCLE_DETECTED"));

        mockMvc.perform(patch(ApiPaths.CATEGORIES_BASE + "/" + rootCatId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("status", "INACTIVE"))))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errors[0].code").value("CATEGORY_HAS_ACTIVE_CHILDREN"));

        // 2. Units of Measure & Product Attributes
        UUID uomId = createUom(ownerAToken, "Kilogram-" + s, "KG-" + s);
        UUID weightAttrId = createAttribute(ownerAToken, "WeightGrams-" + s, "NUMBER");

        // 3. Products: create, filter, detail, images
        UUID productId = createProduct(ownerAToken, childCatId, "Yirgacheffe Beans " + s, "Tomoca");

        mockMvc.perform(get(ApiPaths.PRODUCTS_BASE)
                        .param("categoryId", childCatId.toString())
                        .param("brand", "Tomoca")
                        .param("search", s)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + salesAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[0].id").value(productId.toString()));

        // RBAC: Sales Staff cannot create products
        mockMvc.perform(post(ApiPaths.PRODUCTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + salesAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("categoryId", childCatId, "productName", "Forbidden Product"))))
                .andExpect(status().isForbidden());

        // Invalid image URL rejected
        mockMvc.perform(post(ApiPaths.PRODUCTS_BASE + "/" + productId + "/images")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("imageUrl", "javascript:alert(1)", "imageType", "PRIMARY"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("INVALID_IMAGE_URL"));

        MvcResult imgRes = mockMvc.perform(post(ApiPaths.PRODUCTS_BASE + "/" + productId + "/images")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "imageUrl", "https://cdn.abyssinia.et/products/coffee-" + s + ".jpg",
                                "imageType", "PRIMARY",
                                "altText", "Yirgacheffe 500g bag",
                                "displayOrder", 1
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID imageId = UUID.fromString(readJson(imgRes).get("data").get("id").asString());

        // 4. Variants: incompatible tracking rejected, valid variant created with ETB 4-decimal scale
        mockMvc.perform(post(ApiPaths.PRODUCTS_BASE + "/" + productId + "/variants")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "sku", "COF-BAD-" + s,
                                "variantName", "Invalid Expiry Tracking",
                                "sellingPrice", new BigDecimal("500.00"),
                                "unitOfMeasureId", uomId,
                                "trackingConfiguration", Map.of(
                                        "quantityTrackingEnabled", true,
                                        "serialTrackingEnabled", false,
                                        "batchTrackingEnabled", false,
                                        "expiryTrackingEnabled", true
                                )
                        ))))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errors[0].code").value("INVALID_TRACKING_CONFIGURATION"));

        String sku = "COF-500G-" + s;
        MvcResult varRes = mockMvc.perform(post(ApiPaths.PRODUCTS_BASE + "/" + productId + "/variants")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "sku", sku,
                                "variantName", "500g Whole Bean",
                                "barcode", "89012345-" + s,
                                "sellingPrice", new BigDecimal("850.50"),
                                "unitOfMeasureId", uomId,
                                "trackingConfiguration", Map.of(
                                        "quantityTrackingEnabled", true,
                                        "serialTrackingEnabled", false,
                                        "batchTrackingEnabled", true,
                                        "expiryTrackingEnabled", true
                                ),
                                "attributes", List.of(Map.of(
                                        "productAttributeId", weightAttrId,
                                        "attributeValue", "500"
                                ))
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.currency").value("ETB"))
                .andExpect(jsonPath("$.data.sellingPrice").value(850.5))
                .andExpect(jsonPath("$.data.trackingConfiguration.batchTrackingEnabled").value(true))
                .andExpect(jsonPath("$.data.trackingConfiguration.expiryTrackingEnabled").value(true))
                .andExpect(jsonPath("$.data.attributes", hasSize(1)))
                .andReturn();
        UUID variantId = UUID.fromString(readJson(varRes).get("data").get("id").asString());

        // Duplicate SKU rejected
        mockMvc.perform(post(ApiPaths.PRODUCTS_BASE + "/" + productId + "/variants")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "sku", sku.toLowerCase(),
                                "variantName", "Duplicate SKU",
                                "sellingPrice", new BigDecimal("800.00"),
                                "unitOfMeasureId", uomId
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("DUPLICATE_SKU"));

        // Invalid numeric attribute value rejected
        mockMvc.perform(put(ApiPaths.VARIANTS_BASE + "/" + variantId + "/attributes/" + weightAttrId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("attributeValue", "five-hundred"))))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errors[0].code").value("INVALID_ATTRIBUTE_VALUE_TYPE"));

        // Variant filter & Company B cross-tenant isolation
        mockMvc.perform(get(ApiPaths.VARIANTS_BASE)
                        .param("categoryId", childCatId.toString())
                        .param("sku", sku)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[0].id").value(variantId.toString()));

        mockMvc.perform(get(ApiPaths.VARIANTS_BASE + "/" + variantId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerBToken))
                .andExpect(status().isNotFound());

        // Product detail includes variant & image
        mockMvc.perform(get(ApiPaths.PRODUCTS_BASE + "/" + productId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.variants", hasSize(1)))
                .andExpect(jsonPath("$.data.images", hasSize(1)));

        // Deactivate variant & delete image
        mockMvc.perform(post(ApiPaths.VARIANTS_BASE + "/" + variantId + "/deactivate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("INACTIVE"));

        mockMvc.perform(delete(ApiPaths.PRODUCTS_BASE + "/" + productId + "/images/" + imageId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk());
    }

    @Test
    void customerAddressesContactsUpdatesAndPortalAccessEnforceSingleDefaultsAndIsolation() throws Exception {
        String s = shortRand();

        MvcResult createRes = mockMvc.perform(post(ApiPaths.CUSTOMERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + salesAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "customerType", "BUSINESS",
                                "customerName", "Sheba Hospitality " + s,
                                "email", "procurement-" + s + "@sheba.et",
                                "phoneNumber", "+251911223344",
                                "taxIdentificationNumber", "TIN-" + s
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID customerId = UUID.fromString(readJson(createRes).get("data").get("id").asString());

        // Filter search
        mockMvc.perform(get(ApiPaths.CUSTOMERS_BASE)
                        .param("customerType", "BUSINESS")
                        .param("search", "Sheba Hospitality " + s)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + salesAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[0].id").value(customerId.toString()));

        // Add two addresses, second one marked default -> first default automatically cleared
        MvcResult addr1Res = mockMvc.perform(post(ApiPaths.CUSTOMERS_BASE + "/" + customerId + "/addresses")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + salesAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "addressType", "HEADQUARTERS",
                                "country", "Ethiopia",
                                "city", "Addis Ababa",
                                "subCity", "Kirkos",
                                "isDefault", true
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.isDefault").value(true))
                .andReturn();
        UUID addr1Id = UUID.fromString(readJson(addr1Res).get("data").get("id").asString());

        MvcResult addr2Res = mockMvc.perform(post(ApiPaths.CUSTOMERS_BASE + "/" + customerId + "/addresses")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + salesAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "addressType", "DELIVERY",
                                "city", "Addis Ababa",
                                "subCity", "Bole",
                                "street", "Atlas Road",
                                "isDefault", true
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.isDefault").value(true))
                .andReturn();
        UUID addr2Id = UUID.fromString(readJson(addr2Res).get("data").get("id").asString());

        // Verify addr1 is no longer default and addr2 is default
        mockMvc.perform(get(ApiPaths.CUSTOMERS_BASE + "/" + customerId + "/addresses")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + salesAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[0].id").value(addr2Id.toString()))
                .andExpect(jsonPath("$.data[0].isDefault").value(true))
                .andExpect(jsonPath("$.data[1].id").value(addr1Id.toString()))
                .andExpect(jsonPath("$.data[1].isDefault").value(false));

        // Deactivating addr1 and trying to set it as default fails
        mockMvc.perform(patch(ApiPaths.CUSTOMERS_BASE + "/" + customerId + "/addresses/" + addr1Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + salesAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("status", "INACTIVE", "isDefault", true))))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errors[0].code").value("INACTIVE_DEFAULT_ADDRESS"));

        // Contacts: primary contact replacement
        MvcResult c1Res = mockMvc.perform(post(ApiPaths.CUSTOMERS_BASE + "/" + customerId + "/contacts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + salesAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "contactName", "Dawit Bekele",
                                "phoneNumber", "+251911000111",
                                "position", "Purchasing Lead",
                                "isPrimaryContact", true
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID c1Id = UUID.fromString(readJson(c1Res).get("data").get("id").asString());

        MvcResult c2Res = mockMvc.perform(post(ApiPaths.CUSTOMERS_BASE + "/" + customerId + "/contacts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + salesAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "contactName", "Mekdes Alemu",
                                "email", "mekdes-" + s + "@sheba.et",
                                "isPrimaryContact", true
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID c2Id = UUID.fromString(readJson(c2Res).get("data").get("id").asString());

        // Customer detail view aggregates addresses and contacts
        mockMvc.perform(get(ApiPaths.CUSTOMERS_BASE + "/" + customerId + "/details")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + salesAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.addresses", hasSize(2)))
                .andExpect(jsonPath("$.data.contacts", hasSize(2)))
                .andExpect(jsonPath("$.data.contacts[0].id").value(c2Id.toString()))
                .andExpect(jsonPath("$.data.contacts[0].isPrimaryContact").value(true))
                .andExpect(jsonPath("$.data.contacts[1].id").value(c1Id.toString()))
                .andExpect(jsonPath("$.data.contacts[1].isPrimaryContact").value(false));

        // Update, suspend, and activate customer
        mockMvc.perform(patch(ApiPaths.CUSTOMERS_BASE + "/" + customerId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + salesAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("customerName", "Sheba Group " + s))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.customerName").value("Sheba Group " + s));

        mockMvc.perform(post(ApiPaths.CUSTOMERS_BASE + "/" + customerId + "/suspend")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + salesAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUSPENDED"));

        mockMvc.perform(post(ApiPaths.CUSTOMERS_BASE + "/" + customerId + "/activate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + salesAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        // Portal link + isolated portal address read + IDOR denial for unlinked portal user
        String portalEmail = "portal-" + s + "@sheba.et";
        MvcResult regRes = mockMvc.perform(post(ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "fullName", "Sheba Portal User",
                                "email", portalEmail,
                                "password", STRONG_PASS
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID portalAccountId = UUID.fromString(readJson(regRes).get("data").get("id").asString());

        mockMvc.perform(post(ApiPaths.CUSTOMERS_BASE + "/" + customerId + "/portal-links")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + salesAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("customerAccountId", portalAccountId))))
                .andExpect(status().isCreated());

        String portalToken = loginPortal(portalEmail, STRONG_PASS);
        mockMvc.perform(get(ApiPaths.CUSTOMER_PORTAL_BASE + "/customers/" + customerId + "/addresses")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + portalToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)));

        String unlinkedEmail = "other-portal-" + s + "@evil.et";
        mockMvc.perform(post(ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "fullName", "Other Portal User",
                                "email", unlinkedEmail,
                                "password", STRONG_PASS
                        ))))
                .andExpect(status().isCreated());
        String unlinkedPortalToken = loginPortal(unlinkedEmail, STRONG_PASS);

        mockMvc.perform(get(ApiPaths.CUSTOMER_PORTAL_BASE + "/customers/" + customerId + "/addresses")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + unlinkedPortalToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errors[0].code").value("CUSTOMER_ACCESS_DENIED"));
    }

    @Test
    void supplierLifecycleEnforcesCodeUniquenessPrimaryContactCatalogLookupAndTenantIsolation() throws Exception {
        String s = shortRand();

        // Prepare active catalog variants in Company A and Company B
        UUID catA = createCategory(ownerAToken, null, "SupCatA-" + s);
        UUID uomA = createUom(ownerAToken, "Box-" + s, "BOX-" + s);
        UUID prodA = createProduct(ownerAToken, catA, "Ethiopian Tea " + s, "WushWush");
        UUID variantAId = createVariant(ownerAToken, prodA, "TEA-100-" + s, new BigDecimal("120.00"), uomA);

        UUID catB = createCategory(ownerBToken, null, "SupCatB-" + s);
        UUID uomB = createUom(ownerBToken, "Pack-" + s, "PCK-" + s);
        UUID prodB = createProduct(ownerBToken, catB, "Other Co Item " + s, "BrandB");
        UUID variantBId = createVariant(ownerBToken, prodB, "OTH-100-" + s, new BigDecimal("99.00"), uomB);

        // Create supplier in Company A
        String supplierCode = "SUP-" + s.toUpperCase();
        MvcResult supRes = mockMvc.perform(post(ApiPaths.SUPPLIERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "supplierCode", supplierCode,
                                "supplierName", "Kaffa Growers Cooperative " + s,
                                "taxIdentificationNumber", "SUP-TIN-" + s,
                                "email", "orders-" + s + "@kaffa.et",
                                "phoneNumber", "+251912345678",
                                "address", "Jimma, Oromia, Ethiopia"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.supplierCode").value(supplierCode))
                .andReturn();
        UUID supplierId = UUID.fromString(readJson(supRes).get("data").get("id").asString());

        // Duplicate supplier code in same company rejected
        mockMvc.perform(post(ApiPaths.SUPPLIERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "supplierCode", supplierCode.toLowerCase(),
                                "supplierName", "Duplicate Code Supplier"
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("DUPLICATE_SUPPLIER_CODE"));

        // RBAC: Branch/Warehouse Manager can view suppliers but cannot manage them
        mockMvc.perform(get(ApiPaths.SUPPLIERS_BASE)
                        .param("search", supplierCode)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + managerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(1)));

        mockMvc.perform(post(ApiPaths.SUPPLIERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + managerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("supplierName", "Unauthorized Create"))))
                .andExpect(status().isForbidden());

        // Supplier contacts with single-primary enforcement
        MvcResult c1Res = mockMvc.perform(post(ApiPaths.SUPPLIERS_BASE + "/" + supplierId + "/contacts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "contactName", "Tadesse Girma",
                                "phoneNumber", "+251911777888",
                                "isPrimaryContact", true
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID c1Id = UUID.fromString(readJson(c1Res).get("data").get("id").asString());

        MvcResult c2Res = mockMvc.perform(post(ApiPaths.SUPPLIERS_BASE + "/" + supplierId + "/contacts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "contactName", "Hanna Tesfaye",
                                "email", "hanna-" + s + "@kaffa.et",
                                "isPrimaryContact", true
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID c2Id = UUID.fromString(readJson(c2Res).get("data").get("id").asString());

        // Cross-tenant variant mapping rejected via CatalogLookupPort
        mockMvc.perform(post(ApiPaths.SUPPLIERS_BASE + "/" + supplierId + "/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "productVariantId", variantBId,
                                "lastPurchasePrice", new BigDecimal("50.00"),
                                "isPreferredSupplier", true
                        ))))
                .andExpect(status().isNotFound());

        // Unsupported currency rejected
        mockMvc.perform(post(ApiPaths.SUPPLIERS_BASE + "/" + supplierId + "/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "productVariantId", variantAId,
                                "lastPurchasePrice", new BigDecimal("95.25"),
                                "currency", "USD",
                                "isPreferredSupplier", true
                        ))))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errors[0].code").value("UNSUPPORTED_CURRENCY"));

        // Valid supplier-product mapping
        MvcResult spRes = mockMvc.perform(post(ApiPaths.SUPPLIERS_BASE + "/" + supplierId + "/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "productVariantId", variantAId,
                                "supplierSku", "KAF-TEA-" + s,
                                "lastPurchasePrice", new BigDecimal("95.25"),
                                "currency", "ETB",
                                "isPreferredSupplier", true
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.sku").value("TEA-100-" + s))
                .andExpect(jsonPath("$.data.currency").value("ETB"))
                .andExpect(jsonPath("$.data.isPreferredSupplier").value(true))
                .andReturn();
        UUID mappingId = UUID.fromString(readJson(spRes).get("data").get("id").asString());

        // Duplicate mapping rejected
        mockMvc.perform(post(ApiPaths.SUPPLIERS_BASE + "/" + supplierId + "/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("productVariantId", variantAId))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("DUPLICATE_SUPPLIER_PRODUCT"));

        // Supplier detail aggregates contacts and products; Company B sees 404
        mockMvc.perform(get(ApiPaths.SUPPLIERS_BASE + "/" + supplierId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.contacts", hasSize(2)))
                .andExpect(jsonPath("$.data.contacts[*].id", hasItem(c1Id.toString())))
                .andExpect(jsonPath("$.data.contacts[0].id").value(c2Id.toString()))
                .andExpect(jsonPath("$.data.products", hasSize(1)))
                .andExpect(jsonPath("$.data.products[0].id").value(mappingId.toString()));

        mockMvc.perform(get(ApiPaths.SUPPLIERS_BASE + "/" + supplierId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerBToken))
                .andExpect(status().isNotFound());

        // Remove mapping & deactivate supplier
        mockMvc.perform(delete(ApiPaths.SUPPLIERS_BASE + "/" + supplierId + "/products/" + mappingId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk());

        mockMvc.perform(post(ApiPaths.SUPPLIERS_BASE + "/" + supplierId + "/deactivate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("INACTIVE"));
    }

    // --- Helper methods ---

    private UUID createCompany(String superToken, String code, String name) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.PLATFORM_BASE + "/companies")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + superToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("companyCode", code, "companyName", name))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private UUID createCategory(String token, UUID parentId, String name) throws Exception {
        Map<String, Object> body = parentId != null
                ? Map.of("parentCategoryId", parentId, "categoryName", name)
                : Map.of("categoryName", name);
        MvcResult res = mockMvc.perform(post(ApiPaths.CATEGORIES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(body)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private UUID createUom(String token, String name, String symbol) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.UNITS_OF_MEASURE_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("unitName", name, "unitSymbol", symbol))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private UUID createAttribute(String token, String name, String type) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.ATTRIBUTES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("attributeName", name, "attributeType", type))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private UUID createProduct(String token, UUID categoryId, String name, String brand) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.PRODUCTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("categoryId", categoryId, "productName", name, "brand", brand))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private UUID createVariant(
            String token,
            UUID productId,
            String sku,
            BigDecimal sellingPrice,
            UUID uomId
    ) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.PRODUCTS_BASE + "/" + productId + "/variants")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "sku", sku,
                                "variantName", sku + " Standard",
                                "sellingPrice", sellingPrice,
                                "unitOfMeasureId", uomId
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private UUID roleId(String roleCode) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM roles WHERE role_code = ? AND company_id IS NULL",
                UUID.class,
                roleCode
        );
    }

    private void provisionUserWithMembership(
            UUID companyId,
            String fullName,
            String email,
            String password,
            UUID roleId
    ) {
        String hash = new BCryptPasswordEncoder(10).encode(password);
        UUID userId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO users (id, full_name, email, password_hash, account_status, is_email_verified, is_phone_verified, failed_login_attempts) "
                        + "VALUES (?, ?, ?, ?, 'ACTIVE', true, false, 0)",
                userId, fullName, email.toLowerCase(), hash
        );
        UUID membershipId = UUID.randomUUID();
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
            jdbcTemplate.update(
                    "INSERT INTO memberships (id, company_id, user_id, status, joined_at) VALUES (?, ?, ?, 'ACTIVE', CURRENT_TIMESTAMP)",
                    membershipId, companyId, userId
            );
            jdbcTemplate.update(
                    "INSERT INTO membership_roles (id, company_id, membership_id, role_id, assigned_at) VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP)",
                    UUID.randomUUID(), companyId, membershipId, roleId
            );
        });
    }

    private String loginInternal(String email, String password, UUID companyId) throws Exception {
        Map<String, Object> body = companyId != null
                ? Map.of("email", email, "password", password, "companyId", companyId)
                : Map.of("email", email, "password", password);
        MvcResult res = mockMvc.perform(post(ApiPaths.AUTH_BASE + "/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(body)))
                .andExpect(status().isOk())
                .andReturn();
        return readJson(res).get("data").get("accessToken").asString();
    }

    private String loginPortal(String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        return readJson(res).get("data").get("accessToken").asString();
    }

    private String json(Object value) {
        return objectMapper.writeValueAsString(value);
    }

    private JsonNode readJson(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private String shortRand() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}

