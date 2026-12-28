-- Non-Destructive Archival Script for Legacy Procurement & Supplier Tables
-- Execute ONLY after running inspect-procurement-data.sql and obtaining explicit archival approval
-- on staging or production environments where legacy procurement records must be retained.
-- Copies the 11 procurement/supplier tables into an isolated archive_procurement schema without
-- modifying or deleting the source tables.

\set ON_ERROR_STOP on

BEGIN;
SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true);

CREATE SCHEMA IF NOT EXISTS archive_procurement;

CREATE TABLE IF NOT EXISTS archive_procurement.suppliers AS
SELECT *, CURRENT_TIMESTAMP AS archived_at FROM suppliers WHERE FALSE;
INSERT INTO archive_procurement.suppliers SELECT *, CURRENT_TIMESTAMP FROM suppliers;

CREATE TABLE IF NOT EXISTS archive_procurement.supplier_contacts AS
SELECT *, CURRENT_TIMESTAMP AS archived_at FROM supplier_contacts WHERE FALSE;
INSERT INTO archive_procurement.supplier_contacts SELECT *, CURRENT_TIMESTAMP FROM supplier_contacts;

CREATE TABLE IF NOT EXISTS archive_procurement.supplier_products AS
SELECT *, CURRENT_TIMESTAMP AS archived_at FROM supplier_products WHERE FALSE;
INSERT INTO archive_procurement.supplier_products SELECT *, CURRENT_TIMESTAMP FROM supplier_products;

CREATE TABLE IF NOT EXISTS archive_procurement.company_procurement_policies AS
SELECT *, CURRENT_TIMESTAMP AS archived_at FROM company_procurement_policies WHERE FALSE;
INSERT INTO archive_procurement.company_procurement_policies SELECT *, CURRENT_TIMESTAMP FROM company_procurement_policies;

CREATE TABLE IF NOT EXISTS archive_procurement.purchase_requests AS
SELECT *, CURRENT_TIMESTAMP AS archived_at FROM purchase_requests WHERE FALSE;
INSERT INTO archive_procurement.purchase_requests SELECT *, CURRENT_TIMESTAMP FROM purchase_requests;

CREATE TABLE IF NOT EXISTS archive_procurement.purchase_request_items AS
SELECT *, CURRENT_TIMESTAMP AS archived_at FROM purchase_request_items WHERE FALSE;
INSERT INTO archive_procurement.purchase_request_items SELECT *, CURRENT_TIMESTAMP FROM purchase_request_items;

CREATE TABLE IF NOT EXISTS archive_procurement.purchase_orders AS
SELECT *, CURRENT_TIMESTAMP AS archived_at FROM purchase_orders WHERE FALSE;
INSERT INTO archive_procurement.purchase_orders SELECT *, CURRENT_TIMESTAMP FROM purchase_orders;

CREATE TABLE IF NOT EXISTS archive_procurement.purchase_order_items AS
SELECT *, CURRENT_TIMESTAMP AS archived_at FROM purchase_order_items WHERE FALSE;
INSERT INTO archive_procurement.purchase_order_items SELECT *, CURRENT_TIMESTAMP FROM purchase_order_items;

CREATE TABLE IF NOT EXISTS archive_procurement.procurement_approval_history AS
SELECT *, CURRENT_TIMESTAMP AS archived_at FROM procurement_approval_history WHERE FALSE;
INSERT INTO archive_procurement.procurement_approval_history SELECT *, CURRENT_TIMESTAMP FROM procurement_approval_history;

CREATE TABLE IF NOT EXISTS archive_procurement.goods_receipts AS
SELECT *, CURRENT_TIMESTAMP AS archived_at FROM goods_receipts WHERE FALSE;
INSERT INTO archive_procurement.goods_receipts SELECT *, CURRENT_TIMESTAMP FROM goods_receipts;

CREATE TABLE IF NOT EXISTS archive_procurement.goods_receipt_items AS
SELECT *, CURRENT_TIMESTAMP AS archived_at FROM goods_receipt_items WHERE FALSE;
INSERT INTO archive_procurement.goods_receipt_items SELECT *, CURRENT_TIMESTAMP FROM goods_receipt_items;

SELECT set_config('app.rls_scope', '', true);
COMMIT;

