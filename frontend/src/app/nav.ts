export interface NavItem {
  path: string;
  label: string;
  perms: string[];
}

export interface NavGroup {
  title: string;
  items: NavItem[];
}

/** Menu ; un élément n'apparaît que si l'utilisateur a l'une des permissions. */
export const NAV: NavGroup[] = [
  {
    title: 'Pilotage',
    items: [{ path: '/rapports', label: 'Rapports', perms: ['REPORT_READ'] }],
  },
  {
    title: 'Vente',
    items: [
      { path: '/vente', label: 'Point de vente', perms: ['SALE_CREATE'] },
      { path: '/ventes', label: 'Ventes', perms: ['SALE_CREATE', 'REPORT_READ'] },
      { path: '/retours', label: 'Retours clients', perms: ['RETURN_MANAGE', 'REPORT_READ'] },
      { path: '/clients', label: 'Clients et dettes', perms: ['CUSTOMER_MANAGE', 'SALE_CREATE', 'PAYMENT_MANAGE', 'REPORT_READ'] },
    ],
  },
  {
    title: 'Argent',
    items: [
      { path: '/caisse', label: 'Caisse', perms: ['CASH_OPEN_CLOSE', 'REPORT_READ'] },
      { path: '/depenses', label: 'Dépenses', perms: ['EXPENSE_MANAGE', 'REPORT_READ'] },
      { path: '/paiements', label: 'Paiements', perms: ['PAYMENT_MANAGE', 'REPORT_READ'] },
    ],
  },
  {
    title: 'Achats',
    items: [
      { path: '/achats', label: 'Commandes et réceptions', perms: ['PURCHASE_MANAGE', 'PURCHASE_RECEIVE'] },
      { path: '/fournisseurs', label: 'Fournisseurs', perms: ['SUPPLIER_MANAGE', 'PURCHASE_MANAGE', 'PAYMENT_MANAGE', 'REPORT_READ'] },
    ],
  },
  {
    title: 'Stock',
    items: [
      { path: '/produits', label: 'Produits', perms: ['PRODUCT_READ'] },
      { path: '/stock', label: 'État du stock', perms: ['STOCK_READ'] },
      { path: '/transferts', label: 'Transferts', perms: ['STOCK_TRANSFER', 'STOCK_READ'] },
      { path: '/inventaires', label: 'Inventaires', perms: ['INVENTORY_MANAGE', 'STOCK_READ'] },
    ],
  },
  {
    title: 'Administration',
    items: [
      { path: '/utilisateurs', label: 'Utilisateurs et rôles', perms: ['USER_MANAGE'] },
      { path: '/sauvegardes', label: 'Sauvegardes', perms: ['BACKUP_MANAGE'] },
      { path: '/licence', label: 'Licence', perms: [] },
      { path: '/compte', label: 'Mon compte', perms: [] },
    ],
  },
];

/** Permissions demandées par une adresse (garde de route). */
export function permsFor(path: string): string[] {
  for (const g of NAV) for (const i of g.items) if (i.path === path) return i.perms;
  return [];
}
