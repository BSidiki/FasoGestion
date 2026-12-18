import { Routes } from '@angular/router';
import { authGuard, permGuard } from './core/guards';
import { permsFor } from './nav';

const p = (path: string) => ({ canActivate: [permGuard], data: { perms: permsFor(path) } });

export const routes: Routes = [
  { path: 'connexion', loadComponent: () => import('./features/login/login').then((m) => m.LoginPage) },
  {
    path: '',
    canActivate: [authGuard],
    loadComponent: () => import('./layout/shell').then((m) => m.Shell),
    children: [
      { path: '', pathMatch: 'full', loadComponent: () => import('./features/home/home').then((m) => m.HomePage) },
      { path: 'rapports', ...p('/rapports'), loadComponent: () => import('./features/reports/reports').then((m) => m.ReportsPage) },
      { path: 'vente', ...p('/vente'), loadComponent: () => import('./features/pos/pos').then((m) => m.PosPage) },
      { path: 'ventes', ...p('/ventes'), loadComponent: () => import('./features/sales/sales-list').then((m) => m.SalesListPage) },
      { path: 'ventes/:id', ...p('/ventes'), loadComponent: () => import('./features/sales/sale-detail').then((m) => m.SaleDetailPage) },
      { path: 'retours', ...p('/retours'), loadComponent: () => import('./features/sales/returns-list').then((m) => m.ReturnsListPage) },
      { path: 'retours/:id', ...p('/retours'), loadComponent: () => import('./features/sales/return-detail').then((m) => m.ReturnDetailPage) },
      { path: 'clients', ...p('/clients'), loadComponent: () => import('./features/partners/partners').then((m) => m.CustomersPage) },
      { path: 'clients/:id', ...p('/clients'), loadComponent: () => import('./features/partners/statement').then((m) => m.CustomerStatementPage) },
      { path: 'fournisseurs', ...p('/fournisseurs'), loadComponent: () => import('./features/partners/partners').then((m) => m.SuppliersPage) },
      { path: 'fournisseurs/:id', ...p('/fournisseurs'), loadComponent: () => import('./features/partners/statement').then((m) => m.SupplierStatementPage) },
      { path: 'caisse', ...p('/caisse'), loadComponent: () => import('./features/cash/cash').then((m) => m.CashPage) },
      { path: 'caisse/:id', ...p('/caisse'), loadComponent: () => import('./features/cash/session-detail').then((m) => m.SessionDetailPage) },
      { path: 'depenses', ...p('/depenses'), loadComponent: () => import('./features/expenses/expenses').then((m) => m.ExpensesPage) },
      { path: 'paiements', ...p('/paiements'), loadComponent: () => import('./features/payments/payments').then((m) => m.PaymentsPage) },
      { path: 'achats', ...p('/achats'), loadComponent: () => import('./features/purchases/purchases-list').then((m) => m.PurchasesListPage) },
      { path: 'achats/nouveau', ...p('/achats'), loadComponent: () => import('./features/purchases/purchase-form').then((m) => m.PurchaseFormPage) },
      { path: 'achats/:id/modifier', ...p('/achats'), loadComponent: () => import('./features/purchases/purchase-form').then((m) => m.PurchaseFormPage) },
      { path: 'achats/:id', ...p('/achats'), loadComponent: () => import('./features/purchases/purchase-detail').then((m) => m.PurchaseDetailPage) },
      { path: 'receptions/:id', ...p('/achats'), loadComponent: () => import('./features/purchases/receipt-detail').then((m) => m.ReceiptDetailPage) },
      { path: 'produits', ...p('/produits'), loadComponent: () => import('./features/products/products-list').then((m) => m.ProductsListPage) },
      {
        path: 'produits/importer',
        canActivate: [permGuard],
        data: { perms: ['PRODUCT_MANAGE'] },
        loadComponent: () => import('./features/products/product-import').then((m) => m.ProductImportPage),
      },
      { path: 'produits/nouveau', ...p('/produits'), loadComponent: () => import('./features/products/product-form').then((m) => m.ProductFormPage) },
      { path: 'produits/:id', ...p('/produits'), loadComponent: () => import('./features/products/product-form').then((m) => m.ProductFormPage) },
      { path: 'stock', ...p('/stock'), loadComponent: () => import('./features/stock/stock').then((m) => m.StockPage) },
      { path: 'transferts', ...p('/transferts'), loadComponent: () => import('./features/stock/transfers').then((m) => m.TransfersPage) },
      { path: 'transferts/:id', ...p('/transferts'), loadComponent: () => import('./features/stock/transfer-form').then((m) => m.TransferFormPage) },
      { path: 'inventaires', ...p('/inventaires'), loadComponent: () => import('./features/stock/counts').then((m) => m.CountsPage) },
      { path: 'inventaires/:id', ...p('/inventaires'), loadComponent: () => import('./features/stock/count-form').then((m) => m.CountFormPage) },
      { path: 'utilisateurs', ...p('/utilisateurs'), loadComponent: () => import('./features/admin/users').then((m) => m.UsersPage) },
      { path: 'sauvegardes', ...p('/sauvegardes'), loadComponent: () => import('./features/backup/backups').then((m) => m.BackupsPage) },
      { path: 'personnalisation', ...p('/personnalisation'), loadComponent: () => import('./features/branding/branding').then((m) => m.BrandingPage) },
      { path: 'licence', loadComponent: () => import('./features/license/license').then((m) => m.LicensePage) },
      { path: 'compte', loadComponent: () => import('./features/account/account').then((m) => m.AccountPage) },
    ],
  },
  { path: '**', redirectTo: '' },
];
