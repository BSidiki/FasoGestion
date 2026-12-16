import { Pipe, PipeTransform } from '@angular/core';

// Formats francais calcules par le navigateur (Intl) : aucun fichier de langue a telecharger.
const money0 = new Intl.NumberFormat('fr-FR', { maximumFractionDigits: 0 });
const money2 = new Intl.NumberFormat('fr-FR', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
const qtyFmt = new Intl.NumberFormat('fr-FR', { maximumFractionDigits: 3 });
const dateFmt = new Intl.DateTimeFormat('fr-FR', { day: '2-digit', month: '2-digit', year: 'numeric' });
const dateTimeFmt = new Intl.DateTimeFormat('fr-FR', {
  day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit',
});

/** 12500 -> "12 500 FCFA" ; les centimes ne s'affichent que s'il y en a (avoirs au prorata). */
export function fcfa(v: number | null | undefined): string {
  if (v === null || v === undefined || isNaN(Number(v))) return '';
  const n = Number(v);
  const text = Number.isInteger(Math.round(n * 100) / 100) ? money0.format(n) : money2.format(n);
  return text.replace(/ | /g, ' ') + ' FCFA';
}

export function qty(v: number | null | undefined): string {
  if (v === null || v === undefined) return '';
  return qtyFmt.format(Number(v)).replace(/ | /g, ' ');
}

export function dateTime(v: string | null | undefined): string {
  return v ? dateTimeFmt.format(new Date(v)) : '';
}

export function dateOnly(v: string | null | undefined): string {
  return v ? dateFmt.format(new Date(v)) : '';
}

/** Arrondi au centime, comme la base (round(x, 2)). */
export function round2(v: number): number {
  return Math.round((v + Number.EPSILON) * 100) / 100;
}

/** "2026-12-16" (champ date) -> debut ou fin de journee en ISO, pour les filtres from/to. */
export function dayStart(d: string): string | null {
  return d ? new Date(d + 'T00:00:00').toISOString() : null;
}
export function dayEnd(d: string): string | null {
  return d ? new Date(d + 'T23:59:59.999').toISOString() : null;
}
export function today(): string {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

@Pipe({ name: 'fcfa' })
export class FcfaPipe implements PipeTransform {
  transform(v: number | null | undefined): string {
    return fcfa(v);
  }
}

@Pipe({ name: 'qty' })
export class QtyPipe implements PipeTransform {
  transform(v: number | null | undefined): string {
    return qty(v);
  }
}

@Pipe({ name: 'dt' })
export class DateTimePipe implements PipeTransform {
  transform(v: string | null | undefined, dateOnlyFlag = false): string {
    return dateOnlyFlag ? dateOnly(v) : dateTime(v);
  }
}

// ------------------------------------------------------------ libelles

export const PAYMENT_METHODS: { code: string; label: string }[] = [
  { code: 'CASH', label: 'Espèces' },
  { code: 'ORANGE_MONEY', label: 'Orange Money' },
  { code: 'MOOV_MONEY', label: 'Moov Money' },
  { code: 'BANK_TRANSFER', label: 'Virement' },
  { code: 'OTHER', label: 'Autre' },
];

const LABELS: Record<string, string> = {
  DRAFT: 'Brouillon',
  CONFIRMED: 'Confirmé',
  PARTIALLY_RECEIVED: 'Reçu en partie',
  RECEIVED: 'Reçu',
  CANCELLED: 'Annulé',
  VALIDATED: 'Validé',
  PARTIALLY_RETURNED: 'Retour partiel',
  RETURNED: 'Retourné',
  OPEN: 'Ouverte',
  CLOSED: 'Clôturée',
  PENDING: 'En attente',
  IN: 'Entrée',
  OUT: 'Sortie',
  ACTIVE: 'Active',
  GRACE: 'Délai de grâce',
  EXPIRED: 'Expirée',
  NONE: 'Aucune',
  WAREHOUSE: 'Magasin',
  SHOP_FLOOR: 'Rayon',
  VIRTUAL: 'Virtuel',
  // mouvements de stock et de caisse
  INITIAL_STOCK: 'Stock initial',
  PURCHASE_ENTRY: 'Réception achat',
  SALE_EXIT: 'Vente',
  CUSTOMER_RETURN: 'Retour client',
  INVENTORY_ADJUSTMENT: 'Inventaire',
  LOSS: 'Perte / casse',
  TRANSFER_IN: 'Transfert reçu',
  TRANSFER_OUT: 'Transfert envoyé',
  REVERSAL: 'Annulation',
  SALE: 'Vente',
  CUSTOMER_PAYMENT: 'Règlement client',
  SUPPLIER_PAYMENT: 'Règlement fournisseur',
  EXPENSE: 'Dépense',
  DEPOSIT: 'Apport',
  WITHDRAWAL: 'Retrait',
  OPENING: 'Ouverture',
  CLOSING: 'Clôture',
  ADJUSTMENT: 'Ajustement',
};
for (const m of PAYMENT_METHODS) LABELS[m.code] = m.label;

export function label(code: string | null | undefined): string {
  return code ? (LABELS[code] ?? code) : '';
}

@Pipe({ name: 'label' })
export class LabelPipe implements PipeTransform {
  transform(code: string | null | undefined): string {
    return label(code);
  }
}

export const FORMAT_PIPES = [FcfaPipe, QtyPipe, DateTimePipe, LabelPipe] as const;
