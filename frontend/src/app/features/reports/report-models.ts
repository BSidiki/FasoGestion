import { Uuid } from '../../core/models';

/** Réponses de /api/reports (montants en FCFA, quantités en unité de base). */
export interface Period {
  from: string;
  to: string;
}

export interface SalesTotals {
  period: string;
  salesCount: number;
  grossAmount: number;
  discountAmount: number;
  revenue: number;
  returnsAmount: number;
  netRevenue: number;
  cost: number;
  netCost: number;
  margin: number;
  marginRate: number | null;
  amountPaid: number;
  creditAmount: number;
  averageBasket: number;
}

export interface SalesReport {
  period: Period;
  groupBy: string;
  scope: string;
  total: SalesTotals;
  rows: SalesTotals[];
}

export interface ProductRow {
  productId: Uuid;
  productName: string;
  reference: string | null;
  unitSymbol: string;
  categoryName: string | null;
  quantity: number;
  revenue: number;
  cost: number;
  margin: number;
  marginRate: number | null;
  salesCount: number;
}

export interface ProductsReport {
  period: Period;
  scope: string;
  sort: string;
  totalProducts: number;
  rows: ProductRow[];
}

export interface StockAlert {
  productId: Uuid;
  productName: string;
  reference: string | null;
  unitSymbol: string;
  stockLocationId: Uuid | null;
  stockLocationName: string | null;
  quantityOnHand: number;
  minimumStock: number;
  averageUnitCost: number;
  alert: 'RUPTURE' | 'FAIBLE';
  sold30d: number;
}

export interface StockAlertsReport {
  scope: string;
  ruptures: number;
  faibles: number;
  rows: StockAlert[];
}

export interface DebtRow {
  id: Uuid;
  name: string;
  phone: string | null;
  outstanding: number;
  creditLimit: number | null;
  oldestUnpaidAt: string | null;
  lastPaymentAt: string | null;
}

export interface DebtsReport {
  kind: 'customers' | 'suppliers';
  total: number;
  count: number;
  rows: DebtRow[];
}

export interface MethodTotal {
  direction: 'IN' | 'OUT';
  method: string;
  amount: number;
  count: number;
}

export interface CashRegisterState {
  cashRegisterId: Uuid;
  name: string;
  storeLocationId: Uuid;
  storeLocationName: string;
  active: boolean;
  openSessionId: Uuid | null;
  openedAt: string | null;
  openingAmount: number | null;
  cashIn: number | null;
  cashOut: number | null;
  expectedCash: number | null;
  lastClosedAt: string | null;
  lastDifference: number | null;
}

export interface CashMovementTotal {
  cashRegisterId: Uuid;
  registerName: string;
  movementType: string;
  direction: 'IN' | 'OUT';
  amount: number;
  count: number;
}

export interface CashReport {
  period: Period;
  scope: string;
  registers: CashRegisterState[];
  movements: CashMovementTotal[];
  payments: MethodTotal[];
  cashIn: number;
  cashOut: number;
}

export interface ExpenseRow {
  categoryId: Uuid;
  categoryName: string;
  amount: number;
  count: number;
}

export interface ExpensesReport {
  period: Period;
  scope: string;
  total: number;
  rows: ExpenseRow[];
}

export interface DayPoint {
  day: string;
  netRevenue: number;
  margin: number;
  salesCount: number;
}

export interface Dashboard {
  generatedAt: string;
  scope: string;
  today: string;
  todaySales: SalesTotals;
  yesterdaySales: SalesTotals;
  weekSales: SalesTotals;
  monthSales: SalesTotals;
  last30Days: DayPoint[];
  topProducts: ProductRow[];
  ruptures: number;
  faibles: number;
  stockAlerts: StockAlert[];
  customerDebts: { total: number; count: number };
  supplierDebts: { total: number; count: number };
  topDebtors: DebtRow[];
  registers: CashRegisterState[];
  todayPayments: MethodTotal[];
  monthExpenses: number;
  monthExpensesByCategory: ExpenseRow[];
}
