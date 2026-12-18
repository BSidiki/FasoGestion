export interface NavItem {
  path: string;
  label: string;
  perms: string[];
  /** Nom d'icône (voir shared/icon.ts). */
  icon: string;
}

export interface NavGroup {
  title: string;
  items: NavItem[];
}

/** Menu ; un élément n'apparaît que si l'utilisateur a l'une des permissions. */
export const NAV: NavGroup[] = [
  {
    title: 'Pilotage',
    items: [{ path: '/rapports', label: 'Rapports', perms: ['REPORT_READ'], icon: 'chart' }],
  },
  {
    title: 'Vente',
    items: [
      { path: '/vente', label: 'Point de vente', perms: ['SALE_CREATE'], icon: 'cart' },
      { path: '/ventes', label: 'Ventes', perms: ['SALE_CREATE', 'REPORT_READ'], icon: 'receipt' },
      { path: '/retours', label: 'Retours clients', perms: ['RETURN_MANAGE', 'REPORT_READ'], icon: 'undo' },
      { path: '/clients', label: 'Clients et dettes', perms: ['CUSTOMER_MANAGE', 'SALE_CREATE', 'PAYMENT_MANAGE', 'REPORT_READ'], icon: 'users' },
    ],
  },
  {
    title: 'Argent',
    items: [
      { path: '/caisse', label: 'Caisse', perms: ['CASH_OPEN_CLOSE', 'REPORT_READ'], icon: 'wallet' },
      { path: '/depenses', label: 'Dépenses', perms: ['EXPENSE_MANAGE', 'REPORT_READ'], icon: 'banknote' },
      { path: '/paiements', label: 'Paiements', perms: ['PAYMENT_MANAGE', 'REPORT_READ'], icon: 'card' },
    ],
  },
  {
    title: 'Achats',
    items: [
      { path: '/achats', label: 'Commandes et réceptions', perms: ['PURCHASE_MANAGE', 'PURCHASE_RECEIVE'], icon: 'truck' },
      { path: '/fournisseurs', label: 'Fournisseurs', perms: ['SUPPLIER_MANAGE', 'PURCHASE_MANAGE', 'PAYMENT_MANAGE', 'REPORT_READ'], icon: 'factory' },
    ],
  },
  {
    title: 'Stock',
    items: [
      { path: '/produits', label: 'Produits', perms: ['PRODUCT_READ'], icon: 'package' },
      { path: '/stock', label: 'État du stock', perms: ['STOCK_READ'], icon: 'layers' },
      { path: '/transferts', label: 'Transferts', perms: ['STOCK_TRANSFER', 'STOCK_READ'], icon: 'swap' },
      { path: '/inventaires', label: 'Inventaires', perms: ['INVENTORY_MANAGE', 'STOCK_READ'], icon: 'clipboard' },
    ],
  },
  {
    title: 'Administration',
    items: [
      { path: '/utilisateurs', label: 'Utilisateurs et rôles', perms: ['USER_MANAGE'], icon: 'shield' },
      { path: '/sauvegardes', label: 'Sauvegardes', perms: ['BACKUP_MANAGE'], icon: 'database' },
      { path: '/personnalisation', label: 'Personnalisation', perms: ['SETTINGS_MANAGE'], icon: 'palette' },
      { path: '/licence', label: 'Licence', perms: [], icon: 'key' },
      { path: '/compte', label: 'Mon compte', perms: [], icon: 'user' },
    ],
  },
];

/** Permissions demandées par une adresse (garde de route). */
export function permsFor(path: string): string[] {
  for (const g of NAV) for (const i of g.items) if (i.path === path) return i.perms;
  return [];
}
