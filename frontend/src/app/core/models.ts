// Types des reponses et requetes de l'API FasoGestion (docs/ETAPE5_API.md et docs/ETAPE5_SUITE_API.md).
// Les montants et quantites arrivent en nombres JSON (BigDecimal cote serveur).

export type Uuid = string;

export interface Page<T> {
  items: T[];
  page: number;
  size: number;
  total: number;
}

/** Erreur renvoyee par le serveur (application/problem+json). */
export interface Problem {
  status: number;
  title?: string;
  detail?: string;
  code?: string;
  retryable?: boolean;
  hint?: string;
  dbMessage?: string;
}

// ------------------------------------------------------------ connexion, licence

export interface LoginResult {
  token: string;
  expiresAt: string;
  userId: Uuid;
  storeId: Uuid;
  username: string;
  permissions: string[];
}

export interface Me {
  userId: Uuid;
  storeId: Uuid;
  username: string;
  permissions: string[];
}

export type LicenseState = 'ACTIVE' | 'GRACE' | 'EXPIRED' | 'NONE';

export interface LicenseStatus {
  storeId: Uuid;
  state: LicenseState;
  endsAt: string | null;
  graceDays: number | null;
  restrictedFrom: string | null;
  planCode: string | null;
  maxUsers: number | null;
  maxLocations: number | null;
  canSell: boolean;
  canManageUsersAndLocations: boolean;
  storeCode: string;
  storeName: string;
  planName: string | null;
  billingPeriod: 'MONTHLY' | 'YEARLY' | null;
  startsAt: string | null;
  /** Numéro de la clé enregistrée (null pour un abonnement posé par l'éditeur). */
  licenseSerial: string | null;
  activatedAt: string | null;
  /** Code à communiquer à l'éditeur pour obtenir une clé (identifiant de l'entreprise). */
  installationCode: Uuid;
  /** Vrai si le serveur vérifie les clés avec la clé de TEST du dépôt. */
  testKey: boolean;
}

// ------------------------------------------------------------ referentiels

export interface Unit {
  id: Uuid;
  code: string;
  name: string;
  symbol: string;
}

export interface Category {
  id: Uuid;
  parentId: Uuid | null;
  code: string | null;
  name: string;
  active: boolean;
}

export interface StockLocation {
  id: Uuid;
  code: string;
  name: string;
  type: 'WAREHOUSE' | 'SHOP_FLOOR' | 'VIRTUAL';
  active: boolean;
}

export interface StoreLocation {
  id: Uuid;
  code: string;
  name: string;
  address: string | null;
  phone: string | null;
  active: boolean;
  isDefault: boolean;
  defaultStockLocationId: Uuid | null;
  stockLocationIds: Uuid[];
}

// ------------------------------------------------------------ catalogue

export interface Packaging {
  id: Uuid;
  unitId: Uuid;
  unitCode: string;
  unitSymbol: string;
  conversionFactor: number;
  baseUnit: boolean;
  purchasePrice: number;
  sellingPrice: number;
  active: boolean;
}

export interface Product {
  id: Uuid;
  name: string;
  reference: string | null;
  barcode: string | null;
  description: string | null;
  categoryId: Uuid | null;
  baseUnitId: Uuid;
  minimumStock: number;
  trackStock: boolean;
  active: boolean;
  quantityOnHand: number;
  packagings: Packaging[];
}

export interface ProductSummary {
  id: Uuid;
  name: string;
  reference: string | null;
  barcode: string | null;
  categoryId: Uuid | null;
  baseUnitSymbol: string;
  sellingPrice: number;
  quantityOnHand: number;
  minimumStock: number;
  active: boolean;
}

export interface PriceChange {
  effectiveAt: string;
  purchasePrice: number;
  sellingPrice: number;
  changedBy: Uuid | null;
}

// ------------------------------------------------------------ partenaires

export interface Supplier {
  id: Uuid;
  code: string | null;
  name: string;
  phone: string | null;
  email: string | null;
  address: string | null;
  active: boolean;
}

export interface Customer extends Supplier {
  creditLimit: number | null;
  outstanding: number;
}

export interface PartnerRequest {
  code: string | null;
  name: string;
  phone: string | null;
  email: string | null;
  address: string | null;
  creditLimit?: number | null;
  active: boolean;
}

export interface BalanceRow {
  id: Uuid;
  code: string | null;
  name: string;
  phone: string | null;
  creditLimit: number | null;
  outstanding: number;
}

export interface OpenDocument {
  id: Uuid;
  number: string;
  date: string;
  total: number;
  paid: number;
  returnedCredit: number;
  due: number;
}

export interface Statement {
  id: Uuid;
  name: string;
  openingBalance: number;
  creditLimit: number | null;
  outstanding: number;
  openDocuments: OpenDocument[];
  lastPayments: PaymentView[];
}

// ------------------------------------------------------------ paiements

export type PaymentMethod = 'CASH' | 'ORANGE_MONEY' | 'MOOV_MONEY' | 'BANK_TRANSFER' | 'OTHER';

export interface PaymentView {
  id: Uuid;
  number: string;
  date: string;
  direction: 'IN' | 'OUT';
  method: PaymentMethod;
  amount: number;
  customerId: Uuid | null;
  customerName: string | null;
  supplierId: Uuid | null;
  supplierName: string | null;
  status: string;
  reference: string | null;
  notes: string | null;
  allocated: number;
  unallocated: number;
  allocations: { documentId: Uuid; documentNumber: string; amount: number }[];
  partyOutstanding: number | null;
}

// ------------------------------------------------------------ achats

export type PurchaseStatus = 'DRAFT' | 'CONFIRMED' | 'PARTIALLY_RECEIVED' | 'RECEIVED' | 'CANCELLED';
export type DocumentStatus = 'DRAFT' | 'VALIDATED' | 'CANCELLED';

export interface PurchaseSummary {
  id: Uuid;
  number: string;
  supplierId: Uuid;
  supplierName: string;
  purchaseDate: string;
  status: PurchaseStatus;
  totalAmount: number;
  amountPaid: number;
}

export interface PurchaseLineView {
  id: Uuid;
  productId: Uuid;
  productName: string;
  productUnitId: Uuid;
  unitSymbol: string;
  quantity: number;
  unitCost: number;
  discountAmount: number;
  lineTotal: number;
  receivedQuantity: number;
  remainingQuantity: number;
}

export interface Purchase {
  id: Uuid;
  number: string;
  supplierId: Uuid;
  supplierName: string;
  purchaseDate: string;
  status: PurchaseStatus;
  subtotal: number;
  discountAmount: number;
  totalAmount: number;
  amountPaid: number;
  notes: string | null;
  createdBy: Uuid;
  validatedAt: string | null;
  lines: PurchaseLineView[];
  receipts: { id: Uuid; number: string; status: DocumentStatus; receivedAt: string }[];
}

export interface Receipt {
  id: Uuid;
  number: string;
  purchaseId: Uuid;
  purchaseNumber: string;
  stockLocationId: Uuid;
  receivedAt: string;
  status: DocumentStatus;
  receivedBy: Uuid;
  notes: string | null;
  validatedAt: string | null;
  lines: {
    id: Uuid;
    purchaseItemId: Uuid;
    productId: Uuid;
    productName: string;
    quantityReceived: number;
    baseQuantity: number;
    unitCost: number;
  }[];
}

// ------------------------------------------------------------ ventes

export type SaleStatus = 'DRAFT' | 'VALIDATED' | 'PARTIALLY_RETURNED' | 'RETURNED' | 'CANCELLED';

export interface SaleSummary {
  id: Uuid;
  number: string;
  storeLocationId: Uuid;
  customerId: Uuid | null;
  customerName: string | null;
  saleDate: string;
  status: SaleStatus;
  totalAmount: number;
  amountPaid: number;
}

export interface SaleLineView {
  id: Uuid;
  productId: Uuid;
  productName: string;
  productUnitId: Uuid;
  unitSymbol: string;
  quantity: number;
  unitPrice: number;
  discountAmount: number;
  lineTotal: number;
  returnedQuantity: number;
}

export interface Sale {
  id: Uuid;
  number: string;
  storeLocationId: Uuid;
  stockLocationId: Uuid;
  customerId: Uuid | null;
  customerName: string | null;
  saleDate: string;
  status: SaleStatus;
  subtotal: number;
  discountAmount: number;
  totalAmount: number;
  amountPaid: number;
  remainingDue: number;
  notes: string | null;
  createdBy: Uuid;
  validatedBy: Uuid | null;
  validatedAt: string | null;
  lines: SaleLineView[];
  payments: { method: PaymentMethod; amount: number }[];
}

export interface SalePayment {
  method: PaymentMethod;
  amount: number;
  reference?: string | null;
}

export interface ReturnSummary {
  id: Uuid;
  number: string;
  saleId: Uuid;
  saleNumber: string;
  customerName: string | null;
  returnedAt: string;
  status: DocumentStatus;
  totalCredit: number;
}

export interface SalesReturn {
  id: Uuid;
  number: string;
  saleId: Uuid;
  saleNumber: string;
  customerId: Uuid | null;
  customerName: string | null;
  returnedAt: string;
  reason: string | null;
  status: DocumentStatus;
  restockStockLocationId: Uuid | null;
  totalCredit: number;
  saleRemainingDue: number;
  lines: {
    id: Uuid;
    saleItemId: Uuid;
    productId: Uuid;
    productName: string;
    unitSymbol: string;
    quantity: number;
    baseQuantity: number;
    refundAmount: number;
    restock: boolean;
    conditionNote: string | null;
  }[];
  refunds: { paymentId: Uuid; paymentNumber: string; method: PaymentMethod; amount: number }[];
}

// ------------------------------------------------------------ stock

export interface StockBalance {
  productId: Uuid;
  productName: string;
  reference: string | null;
  baseUnitSymbol: string;
  stockLocationId: Uuid;
  stockLocationName: string;
  quantityOnHand: number;
  averageUnitCost: number;
  stockValue: number;
  minimumStock: number;
  belowMinimum: boolean;
}

export interface StockMovement {
  id: Uuid;
  occurredAt: string;
  stockLocationId: Uuid;
  productId: Uuid;
  type: string;
  quantityDelta: number;
  unitCost: number;
  totalCost: number;
  quantityAfter: number;
  averageCostAfter: number;
  note: string | null;
  createdBy: Uuid;
}

export interface TransferSummary {
  id: Uuid;
  number: string;
  sourceName: string;
  destinationName: string;
  status: DocumentStatus;
  transferredAt: string;
  lineCount: number;
}

export interface Transfer {
  id: Uuid;
  number: string;
  sourceStockLocationId: Uuid;
  sourceName: string;
  destinationStockLocationId: Uuid;
  destinationName: string;
  status: DocumentStatus;
  transferredAt: string;
  validatedAt: string | null;
  lines: { id: Uuid; productId: Uuid; productName: string; baseUnitSymbol: string; quantity: number; unitCostSnapshot: number | null }[];
}

export interface CountSummary {
  id: Uuid;
  number: string;
  stockLocationName: string;
  status: DocumentStatus;
  countedAt: string;
  lineCount: number;
}

export interface InventoryCount {
  id: Uuid;
  number: string;
  stockLocationId: Uuid;
  stockLocationName: string;
  status: DocumentStatus;
  countedAt: string;
  validatedAt: string | null;
  totalDifferenceValue: number | null;
  lines: {
    id: Uuid;
    productId: Uuid;
    productName: string;
    baseUnitSymbol: string;
    theoreticalQuantity: number;
    countedQuantity: number;
    differenceQuantity: number;
    unitCostSnapshot: number | null;
    differenceValue: number | null;
  }[];
}

// ------------------------------------------------------------ caisse, depenses

export interface CashRegister {
  id: Uuid;
  storeLocationId: Uuid;
  storeLocationName: string;
  code: string;
  name: string;
  active: boolean;
  openSessionId: Uuid | null;
}

export interface CashSessionSummary {
  id: Uuid;
  cashRegisterId: Uuid;
  registerName: string;
  status: 'OPEN' | 'CLOSED';
  openedAt: string;
  closedAt: string | null;
  openingAmount: number;
  expectedCash: number | null;
  differenceAmount: number | null;
}

export interface CashSession {
  id: Uuid;
  cashRegisterId: Uuid;
  registerName: string;
  storeLocationId: Uuid;
  status: 'OPEN' | 'CLOSED';
  openedBy: Uuid;
  openedAt: string;
  openingAmount: number;
  cashIn: number;
  cashOut: number;
  expectedCash: number;
  actualClosingAmount: number | null;
  differenceAmount: number | null;
  closedBy: Uuid | null;
  closedAt: string | null;
  movements: {
    id: Uuid;
    occurredAt: string;
    type: string;
    direction: 'IN' | 'OUT';
    amount: number;
    paymentId: Uuid | null;
    paymentNumber: string | null;
    description: string | null;
  }[];
}

export interface ExpenseCategory {
  id: Uuid;
  code: string;
  name: string;
  active: boolean;
}

export interface Expense {
  id: Uuid;
  number: string;
  expenseDate: string;
  expenseCategoryId: Uuid;
  categoryName: string;
  storeLocationId: Uuid | null;
  description: string;
  amount: number;
  method: PaymentMethod;
  paymentId: Uuid | null;
  paymentNumber: string | null;
  status: string;
  createdBy: Uuid;
}

// ------------------------------------------------------------ utilisateurs

export interface RoleRef {
  id: Uuid;
  code: string;
  name: string;
}

export interface AppUser {
  id: Uuid;
  username: string;
  firstName: string | null;
  lastName: string | null;
  phone: string | null;
  email: string | null;
  active: boolean;
  lastLoginAt: string | null;
  createdAt: string;
  roles: RoleRef[];
  storeLocationIds: Uuid[];
}

export interface Role {
  id: Uuid;
  code: string;
  name: string;
  description: string | null;
  systemRole: boolean;
  permissions: string[];
  userCount: number;
}

export interface PermissionDef {
  code: string;
  name: string;
}

// ------------------------------------------------------------ sauvegardes

export type BackupKind = 'MANUAL' | 'AUTO' | 'SAFETY' | 'IMPORTED';

export interface BackupCompany {
  id: string;
  code: string;
  name: string;
}

export interface BackupView {
  name: string;
  size: number;
  createdAt: string | null;
  kind: BackupKind;
  label: string | null;
  createdBy: string | null;
  schemaVersion: string | null;
  companies: BackupCompany[];
  tables: number;
  rows: number;
  restorable: boolean;
  problem: string | null;
}

export interface BackupOverview {
  directory: string;
  schedule: string;
  scheduleText: string;
  keepAutomatic: number;
  keepSafety: number;
  mirrorDirectory: string | null;
  tools: {
    ok: boolean;
    pgDumpPath: string | null;
    pgDumpVersion: string | null;
    serverVersion: string | null;
    message: string | null;
  };
  lastAutomatic: { at: string; ok: boolean; name: string | null; message: string | null } | null;
  currentSchemaVersion: string | null;
  backups: BackupView[];
}

export interface BackupVerifyResult {
  name: string;
  ok: boolean;
  checkedAt: string;
  tables: number;
  rows: number;
  message: string;
}

export interface BackupRestoreResult {
  name: string;
  safetyBackup: string;
  restoredSchemaVersion: string | null;
  currentSchemaVersion: string | null;
  migrated: boolean;
  tables: number;
  rows: number;
}

export interface BackupDrive {
  path: string;
  label: string;
  fileSystem: string;
  freeBytes: number;
  totalBytes: number;
  removable: boolean;
}

export interface ExternalBackup {
  path: string;
  name: string;
  size: number;
  createdAt: string | null;
  kind: BackupKind | null;
  label: string | null;
  companies: BackupCompany[];
  sameCompany: boolean;
  problem: string | null;
}
