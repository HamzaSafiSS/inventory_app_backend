-- Phase 7: Core Business Module Development Schema
-- Modules: Tenant Management (settings & policies), Product Catalog, Customer Management (addresses & contacts), Supplier Management.
-- Enforces tenant-aware foreign keys, PostgreSQL numeric monetary precision (NUMERIC(19,4)), check constraints, and FORCE ROW LEVEL SECURITY.

-- =============================================================================
-- 1. Tenant Management: Company Settings and Inventory Policies
-- =============================================================================

CREATE TABLE IF NOT EXISTS company_settings (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    setting_category VARCHAR(80) NOT NULL,
    setting_key VARCHAR(120) NOT NULL,
    setting_value TEXT NOT NULL,
    description TEXT,
    updated_by_user_id UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_company_settings_company_cat_key UNIQUE (company_id, setting_category, setting_key),
    CONSTRAINT chk_company_settings_category_nonblank CHECK (CHAR_LENGTH(TRIM(setting_category)) > 0),
    CONSTRAINT chk_company_settings_key_nonblank CHECK (CHAR_LENGTH(TRIM(setting_key)) > 0)
);

CREATE INDEX IF NOT EXISTS idx_company_settings_company_category
    ON company_settings (company_id, setting_category);

CREATE TABLE IF NOT EXISTS company_inventory_policies (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    online_reservation_duration_minutes INTEGER NOT NULL DEFAULT 30,
    reservation_expiry_conditions TEXT,
    default_reservation_policy VARCHAR(60) NOT NULL DEFAULT 'FULL_QUANTITY_REQUIRED',
    staff_order_auto_expire BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_company_inventory_policies_company UNIQUE (company_id),
    CONSTRAINT chk_company_inventory_policies_duration CHECK (online_reservation_duration_minutes BETWEEN 1 AND 43200),
    CONSTRAINT chk_company_inventory_policies_policy CHECK (
        default_reservation_policy IN ('FULL_QUANTITY_REQUIRED', 'STAFF_NO_AUTO_EXPIRY', 'ONLINE_TIMED_EXPIRY')
    )
);

-- =============================================================================
-- 2. Product Catalog Management
-- =============================================================================

CREATE TABLE IF NOT EXISTS categories (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    parent_category_id UUID,
    category_name VARCHAR(150) NOT NULL,
    description TEXT,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_categories_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_categories_company_parent FOREIGN KEY (company_id, parent_category_id) REFERENCES categories (company_id, id),
    CONSTRAINT chk_categories_not_self_parent CHECK (parent_category_id IS NULL OR parent_category_id <> id),
    CONSTRAINT chk_categories_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_categories_company_parent_name
    ON categories (
        company_id,
        COALESCE(parent_category_id, '00000000-0000-0000-0000-000000000000'::uuid),
        LOWER(category_name)
    );

CREATE INDEX IF NOT EXISTS idx_categories_company_parent
    ON categories (company_id, parent_category_id);

CREATE INDEX IF NOT EXISTS idx_categories_company_status
    ON categories (company_id, status);

CREATE TABLE IF NOT EXISTS units_of_measure (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    unit_name VARCHAR(100) NOT NULL,
    unit_symbol VARCHAR(30) NOT NULL,
    description TEXT,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_units_of_measure_company_id UNIQUE (company_id, id),
    CONSTRAINT chk_units_of_measure_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_units_of_measure_company_name
    ON units_of_measure (company_id, LOWER(unit_name));

CREATE UNIQUE INDEX IF NOT EXISTS uq_units_of_measure_company_symbol
    ON units_of_measure (company_id, LOWER(unit_symbol));

CREATE TABLE IF NOT EXISTS products (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    category_id UUID NOT NULL,
    product_name VARCHAR(200) NOT NULL,
    description TEXT,
    brand VARCHAR(120),
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_products_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_products_company_category FOREIGN KEY (company_id, category_id) REFERENCES categories (company_id, id),
    CONSTRAINT chk_products_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

CREATE INDEX IF NOT EXISTS idx_products_company_category
    ON products (company_id, category_id);

CREATE INDEX IF NOT EXISTS idx_products_company_name
    ON products (company_id, LOWER(product_name));

CREATE INDEX IF NOT EXISTS idx_products_company_status
    ON products (company_id, status);

CREATE TABLE IF NOT EXISTS product_variants (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    product_id UUID NOT NULL,
    sku VARCHAR(100) NOT NULL,
    variant_name VARCHAR(200) NOT NULL,
    barcode VARCHAR(100),
    selling_price NUMERIC(19, 4) NOT NULL,
    currency VARCHAR(3) NOT NULL DEFAULT 'ETB',
    unit_of_measure_id UUID NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_product_variants_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_product_variants_company_product FOREIGN KEY (company_id, product_id) REFERENCES products (company_id, id),
    CONSTRAINT fk_product_variants_company_uom FOREIGN KEY (company_id, unit_of_measure_id) REFERENCES units_of_measure (company_id, id),
    CONSTRAINT chk_product_variants_selling_price CHECK (selling_price >= 0),
    CONSTRAINT chk_product_variants_currency CHECK (CHAR_LENGTH(TRIM(currency)) = 3),
    CONSTRAINT chk_product_variants_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_product_variants_company_sku
    ON product_variants (company_id, LOWER(sku));

CREATE UNIQUE INDEX IF NOT EXISTS uq_product_variants_company_barcode
    ON product_variants (company_id, LOWER(barcode))
    WHERE barcode IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_product_variants_company_product
    ON product_variants (company_id, product_id);

CREATE INDEX IF NOT EXISTS idx_product_variants_company_uom
    ON product_variants (company_id, unit_of_measure_id);

CREATE INDEX IF NOT EXISTS idx_product_variants_company_status
    ON product_variants (company_id, status);

CREATE TABLE IF NOT EXISTS product_attributes (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    attribute_name VARCHAR(120) NOT NULL,
    attribute_type VARCHAR(30) NOT NULL DEFAULT 'TEXT',
    description TEXT,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_product_attributes_company_id UNIQUE (company_id, id),
    CONSTRAINT chk_product_attributes_type CHECK (attribute_type IN ('TEXT', 'NUMBER', 'BOOLEAN', 'SELECT')),
    CONSTRAINT chk_product_attributes_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_product_attributes_company_name
    ON product_attributes (company_id, LOWER(attribute_name));

CREATE TABLE IF NOT EXISTS variant_attribute_values (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    product_variant_id UUID NOT NULL,
    product_attribute_id UUID NOT NULL,
    attribute_value VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_vav_company_variant FOREIGN KEY (company_id, product_variant_id) REFERENCES product_variants (company_id, id),
    CONSTRAINT fk_vav_company_attribute FOREIGN KEY (company_id, product_attribute_id) REFERENCES product_attributes (company_id, id),
    CONSTRAINT uq_variant_attribute_values_variant_attr UNIQUE (product_variant_id, product_attribute_id)
);

CREATE INDEX IF NOT EXISTS idx_vav_company_variant
    ON variant_attribute_values (company_id, product_variant_id);

CREATE TABLE IF NOT EXISTS product_tracking_configurations (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    product_variant_id UUID NOT NULL,
    quantity_tracking_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    serial_tracking_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    batch_tracking_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    expiry_tracking_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_tracking_cfg_company_variant FOREIGN KEY (company_id, product_variant_id) REFERENCES product_variants (company_id, id),
    CONSTRAINT uq_tracking_cfg_variant UNIQUE (product_variant_id),
    CONSTRAINT chk_tracking_cfg_quantity_required CHECK (quantity_tracking_enabled = TRUE),
    CONSTRAINT chk_tracking_cfg_expiry_requires_batch CHECK (NOT expiry_tracking_enabled OR batch_tracking_enabled)
);

CREATE TABLE IF NOT EXISTS product_images (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    product_id UUID NOT NULL,
    image_url VARCHAR(1000) NOT NULL,
    image_type VARCHAR(30) NOT NULL DEFAULT 'GALLERY',
    alt_text VARCHAR(255),
    display_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_product_images_company_product FOREIGN KEY (company_id, product_id) REFERENCES products (company_id, id),
    CONSTRAINT chk_product_images_type CHECK (image_type IN ('PRIMARY', 'GALLERY', 'THUMBNAIL')),
    CONSTRAINT chk_product_images_display_order CHECK (display_order >= 0)
);

CREATE INDEX IF NOT EXISTS idx_product_images_company_product_order
    ON product_images (company_id, product_id, display_order);

-- =============================================================================
-- 3. Customer Management: Addresses, Contacts, and Customer Lookup Indexes
-- =============================================================================

CREATE INDEX IF NOT EXISTS idx_customers_company_name
    ON customers (company_id, LOWER(customer_name));

CREATE INDEX IF NOT EXISTS idx_customers_company_status
    ON customers (company_id, status);

CREATE TABLE IF NOT EXISTS customer_addresses (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    customer_id UUID NOT NULL,
    address_type VARCHAR(30) NOT NULL DEFAULT 'DELIVERY',
    country VARCHAR(100) NOT NULL DEFAULT 'Ethiopia',
    region VARCHAR(100),
    city VARCHAR(100) NOT NULL,
    sub_city VARCHAR(100),
    street VARCHAR(200),
    address_description TEXT,
    is_default BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_customer_addresses_company_customer FOREIGN KEY (company_id, customer_id) REFERENCES customers (company_id, id),
    CONSTRAINT chk_customer_addresses_type CHECK (address_type IN ('BILLING', 'DELIVERY', 'HEADQUARTERS', 'OTHER')),
    CONSTRAINT chk_customer_addresses_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_customer_addresses_single_default
    ON customer_addresses (customer_id)
    WHERE is_default = TRUE;

CREATE INDEX IF NOT EXISTS idx_customer_addresses_company_customer
    ON customer_addresses (company_id, customer_id);

CREATE TABLE IF NOT EXISTS customer_contacts (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    customer_id UUID NOT NULL,
    contact_name VARCHAR(150) NOT NULL,
    email VARCHAR(255),
    phone_number VARCHAR(32),
    position VARCHAR(100),
    is_primary_contact BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_customer_contacts_company_customer FOREIGN KEY (company_id, customer_id) REFERENCES customers (company_id, id),
    CONSTRAINT chk_customer_contacts_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_customer_contacts_single_primary
    ON customer_contacts (customer_id)
    WHERE is_primary_contact = TRUE;

CREATE INDEX IF NOT EXISTS idx_customer_contacts_company_customer
    ON customer_contacts (company_id, customer_id);

-- =============================================================================
-- 4. Supplier Management
-- =============================================================================

CREATE TABLE IF NOT EXISTS suppliers (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    supplier_code VARCHAR(50),
    supplier_name VARCHAR(200) NOT NULL,
    business_registration_number VARCHAR(100),
    tax_identification_number VARCHAR(100),
    email VARCHAR(255),
    phone_number VARCHAR(32),
    address TEXT,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_suppliers_company_id UNIQUE (company_id, id),
    CONSTRAINT chk_suppliers_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_suppliers_company_code
    ON suppliers (company_id, LOWER(supplier_code))
    WHERE supplier_code IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_suppliers_company_name
    ON suppliers (company_id, LOWER(supplier_name));

CREATE INDEX IF NOT EXISTS idx_suppliers_company_status
    ON suppliers (company_id, status);

CREATE TABLE IF NOT EXISTS supplier_contacts (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    supplier_id UUID NOT NULL,
    contact_name VARCHAR(150) NOT NULL,
    email VARCHAR(255),
    phone_number VARCHAR(32),
    position VARCHAR(100),
    is_primary_contact BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_supplier_contacts_company_supplier FOREIGN KEY (company_id, supplier_id) REFERENCES suppliers (company_id, id),
    CONSTRAINT chk_supplier_contacts_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_supplier_contacts_single_primary
    ON supplier_contacts (supplier_id)
    WHERE is_primary_contact = TRUE;

CREATE INDEX IF NOT EXISTS idx_supplier_contacts_company_supplier
    ON supplier_contacts (company_id, supplier_id);

CREATE TABLE IF NOT EXISTS supplier_products (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    supplier_id UUID NOT NULL,
    product_variant_id UUID NOT NULL,
    supplier_sku VARCHAR(100),
    last_purchase_price NUMERIC(19, 4),
    currency VARCHAR(3) NOT NULL DEFAULT 'ETB',
    is_preferred_supplier BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_supplier_products_company_supplier FOREIGN KEY (company_id, supplier_id) REFERENCES suppliers (company_id, id),
    CONSTRAINT fk_supplier_products_company_variant FOREIGN KEY (company_id, product_variant_id) REFERENCES product_variants (company_id, id),
    CONSTRAINT uq_supplier_products_supplier_variant UNIQUE (company_id, supplier_id, product_variant_id),
    CONSTRAINT chk_supplier_products_price CHECK (last_purchase_price IS NULL OR last_purchase_price >= 0),
    CONSTRAINT chk_supplier_products_currency CHECK (CHAR_LENGTH(TRIM(currency)) = 3),
    CONSTRAINT chk_supplier_products_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

CREATE INDEX IF NOT EXISTS idx_supplier_products_company_supplier
    ON supplier_products (company_id, supplier_id);

CREATE INDEX IF NOT EXISTS idx_supplier_products_company_variant
    ON supplier_products (company_id, product_variant_id);

-- =============================================================================
-- 5. PostgreSQL Row-Level Security (FORCE ROW LEVEL SECURITY on all new tenant tables)
-- =============================================================================

ALTER TABLE company_settings ENABLE ROW LEVEL SECURITY;
ALTER TABLE company_settings FORCE ROW LEVEL SECURITY;
CREATE POLICY company_settings_tenant_isolation ON company_settings
    USING (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    )
    WITH CHECK (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    );

ALTER TABLE company_inventory_policies ENABLE ROW LEVEL SECURITY;
ALTER TABLE company_inventory_policies FORCE ROW LEVEL SECURITY;
CREATE POLICY company_inventory_policies_tenant_isolation ON company_inventory_policies
    USING (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    )
    WITH CHECK (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    );

ALTER TABLE categories ENABLE ROW LEVEL SECURITY;
ALTER TABLE categories FORCE ROW LEVEL SECURITY;
CREATE POLICY categories_tenant_isolation ON categories
    USING (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    )
    WITH CHECK (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    );

ALTER TABLE units_of_measure ENABLE ROW LEVEL SECURITY;
ALTER TABLE units_of_measure FORCE ROW LEVEL SECURITY;
CREATE POLICY units_of_measure_tenant_isolation ON units_of_measure
    USING (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    )
    WITH CHECK (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    );

ALTER TABLE products ENABLE ROW LEVEL SECURITY;
ALTER TABLE products FORCE ROW LEVEL SECURITY;
CREATE POLICY products_tenant_isolation ON products
    USING (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    )
    WITH CHECK (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    );

ALTER TABLE product_variants ENABLE ROW LEVEL SECURITY;
ALTER TABLE product_variants FORCE ROW LEVEL SECURITY;
CREATE POLICY product_variants_tenant_isolation ON product_variants
    USING (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    )
    WITH CHECK (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    );

ALTER TABLE product_attributes ENABLE ROW LEVEL SECURITY;
ALTER TABLE product_attributes FORCE ROW LEVEL SECURITY;
CREATE POLICY product_attributes_tenant_isolation ON product_attributes
    USING (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    )
    WITH CHECK (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    );

ALTER TABLE variant_attribute_values ENABLE ROW LEVEL SECURITY;
ALTER TABLE variant_attribute_values FORCE ROW LEVEL SECURITY;
CREATE POLICY variant_attribute_values_tenant_isolation ON variant_attribute_values
    USING (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    )
    WITH CHECK (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    );

ALTER TABLE product_tracking_configurations ENABLE ROW LEVEL SECURITY;
ALTER TABLE product_tracking_configurations FORCE ROW LEVEL SECURITY;
CREATE POLICY product_tracking_configurations_tenant_isolation ON product_tracking_configurations
    USING (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    )
    WITH CHECK (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    );

ALTER TABLE product_images ENABLE ROW LEVEL SECURITY;
ALTER TABLE product_images FORCE ROW LEVEL SECURITY;
CREATE POLICY product_images_tenant_isolation ON product_images
    USING (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    )
    WITH CHECK (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    );

ALTER TABLE customer_addresses ENABLE ROW LEVEL SECURITY;
ALTER TABLE customer_addresses FORCE ROW LEVEL SECURITY;
CREATE POLICY customer_addresses_tenant_isolation ON customer_addresses
    USING (
        company_id = app_current_company_id()
        OR app_current_rls_scope() IN ('PLATFORM_ADMIN', 'CUSTOMER_PORTAL')
    )
    WITH CHECK (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    );

ALTER TABLE customer_contacts ENABLE ROW LEVEL SECURITY;
ALTER TABLE customer_contacts FORCE ROW LEVEL SECURITY;
CREATE POLICY customer_contacts_tenant_isolation ON customer_contacts
    USING (
        company_id = app_current_company_id()
        OR app_current_rls_scope() IN ('PLATFORM_ADMIN', 'CUSTOMER_PORTAL')
    )
    WITH CHECK (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    );

ALTER TABLE suppliers ENABLE ROW LEVEL SECURITY;
ALTER TABLE suppliers FORCE ROW LEVEL SECURITY;
CREATE POLICY suppliers_tenant_isolation ON suppliers
    USING (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    )
    WITH CHECK (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    );

ALTER TABLE supplier_contacts ENABLE ROW LEVEL SECURITY;
ALTER TABLE supplier_contacts FORCE ROW LEVEL SECURITY;
CREATE POLICY supplier_contacts_tenant_isolation ON supplier_contacts
    USING (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    )
    WITH CHECK (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    );

ALTER TABLE supplier_products ENABLE ROW LEVEL SECURITY;
ALTER TABLE supplier_products FORCE ROW LEVEL SECURITY;
CREATE POLICY supplier_products_tenant_isolation ON supplier_products
    USING (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    )
    WITH CHECK (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    );

