import { Component, computed, effect, inject, signal, viewChild } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Api } from '../../core/api';
import { Auth } from '../../core/auth';
import { FORMAT_PIPES, PAYMENT_METHODS, round2 } from '../../core/format';
import { CashRegister, Customer, Product, Sale, StoreLocation } from '../../core/models';
import { Notify } from '../../core/notify';
import { RefData } from '../../core/refdata';
import { BrandingStore } from '../../core/branding';
import { ProductPicker } from '../../shared/product-picker';

interface CartLine {
  productId: string;
  name: string;
  packagings: Product['packagings'];
  productUnitId: string;
  quantity: number;
  unitPrice: number;
  stockBase: number;
  trackStock: boolean;
}

interface PayLine {
  method: string;
  amount: number | null;
  reference: string;
}

const CART_KEY = 'fasogestion.pos.cart';

/**
 * Point de vente : panier, client, règlements. L'encaissement est une seule requête
 * (POST /api/sales/counter) : si la base refuse (stock, plafond de crédit…), rien n'est enregistré.
 */
@Component({
  selector: 'fg-pos',
  imports: [FormsModule, RouterLink, ProductPicker, ...FORMAT_PIPES],
  template: `
    <div class="page-head">
      <h1>Point de vente</h1>
      <div class="inline-fields">
        @if (stores().length > 1) {
          <select [ngModel]="storeId()" (ngModelChange)="setStore($event)" aria-label="Boutique">
            @for (s of stores(); track s.id) { <option [value]="s.id">{{ s.name }}</option> }
          </select>
        }
        @if (registers().length > 1) {
          <select [ngModel]="registerId()" (ngModelChange)="registerId.set($event)" aria-label="Caisse">
            @for (r of registers(); track r.id) { <option [value]="r.id">{{ r.name }}{{ r.openSessionId ? '' : ' (fermée)' }}</option> }
          </select>
        }
      </div>
    </div>

    @if (registersLoaded() && !sessionId()) {
      <div class="banner warn">
        Aucune caisse ouverte pour cette boutique : les paiements en espèces sont impossibles.
        @if (auth.has('CASH_OPEN_CLOSE')) { <a routerLink="/caisse">Ouvrir la caisse</a> }
      </div>
    }

    <div class="pos">
      <section class="card pos-cart">
        <fg-product-picker #picker placeholder="Scanner ou rechercher un produit…" (picked)="add($event)" />

        @if (cart().length === 0) {
          <p class="empty">Le panier est vide. Recherchez un produit ou scannez son code-barres.</p>
        } @else {
          <div class="cart-lines">
            @for (l of cart(); track l.productId + l.productUnitId; let i = $index) {
              <div class="cart-line" [class.warn-line]="overStock(l)">
                <div class="cl-name">
                  <strong>{{ l.name }}</strong>
                  @if (overStock(l)) { <span class="danger small-text">Stock disponible : {{ l.stockBase | qty }}</span> }
                </div>
                <select class="cl-unit" [ngModel]="l.productUnitId" (ngModelChange)="changeUnit(i, $event)" aria-label="Conditionnement">
                  @for (p of l.packagings; track p.id) {
                    @if (p.active) { <option [value]="p.id">{{ p.unitSymbol }}{{ p.baseUnit ? '' : ' de ' + (p.conversionFactor | qty) }}</option> }
                  }
                </select>
                <div class="qty-box">
                  <button type="button" class="btn small" (click)="bump(i, -1)" aria-label="Moins">−</button>
                  <input type="number" inputmode="decimal" min="0" step="any" [ngModel]="l.quantity" (ngModelChange)="setQty(i, $event)" aria-label="Quantité" />
                  <button type="button" class="btn small" (click)="bump(i, 1)" aria-label="Plus">+</button>
                </div>
                <input class="cl-price" type="number" inputmode="decimal" min="0" step="any" [ngModel]="l.unitPrice" (ngModelChange)="setPrice(i, $event)" aria-label="Prix unitaire" />
                <span class="cl-total">{{ lineTotal(l) | fcfa }}</span>
                <button type="button" class="btn small danger-btn" (click)="remove(i)" aria-label="Retirer">✕</button>
              </div>
            }
          </div>
          <button type="button" class="btn small ghost" (click)="clear()">Vider le panier</button>
        }
      </section>

      <section class="card pos-pay">
        <label>Client
          <select [(ngModel)]="customerId" (ngModelChange)="onCustomer()">
            <option [ngValue]="null">Client de passage</option>
            @for (c of customers(); track c.id) { <option [ngValue]="c.id">{{ c.name }}{{ c.phone ? ' · ' + c.phone : '' }}</option> }
          </select>
        </label>
        @if (customer(); as c) {
          @if (c.outstanding !== null && c.outstanding !== undefined) { <p class="muted small-text">Doit déjà {{ c.outstanding | fcfa }}{{ c.creditLimit ? ' · plafond ' + (c.creditLimit | fcfa) : '' }}</p> }
        }

        <div class="totals">
          <div><span>Sous-total</span><span>{{ subtotal() | fcfa }}</span></div>
          <div>
            <span>Remise</span>
            <input type="number" inputmode="decimal" min="0" step="any" class="narrow" [ngModel]="discount()" (ngModelChange)="discount.set(+$event || 0)" aria-label="Remise" />
          </div>
          <div class="grand"><span>Total</span><span>{{ total() | fcfa }}</span></div>
        </div>

        <h3>Règlement</h3>
        @for (p of payments(); track $index; let i = $index) {
          <div class="pay-line">
            <select [ngModel]="p.method" (ngModelChange)="setPay(i, 'method', $event)" aria-label="Mode de paiement">
              @for (m of methods; track m.code) { <option [value]="m.code">{{ m.label }}</option> }
            </select>
            <input type="number" inputmode="decimal" min="0" step="any" [ngModel]="p.amount" (ngModelChange)="setPay(i, 'amount', $event)"
                   [placeholder]="p.method === 'CASH' ? 'Montant reçu' : 'Montant'" aria-label="Montant" />
            @if (p.method !== 'CASH') {
              <input [ngModel]="p.reference" (ngModelChange)="setPay(i, 'reference', $event)" placeholder="N° transaction" aria-label="Référence" />
            }
            @if (payments().length > 1) { <button type="button" class="btn small ghost" (click)="removePay(i)" aria-label="Retirer">✕</button> }
          </div>
        }
        <div class="quick-pay">
          <button type="button" class="btn small" (click)="exact()">Montant exact</button>
          <button type="button" class="btn small" (click)="addPay()">+ Autre mode</button>
        </div>

        <div class="totals">
          @if (change() > 0) { <div class="grand ok"><span>Monnaie à rendre</span><span>{{ change() | fcfa }}</span></div> }
          @if (remaining() > 0) {
            <div [class.danger]="!customerId"><span>{{ customerId ? 'Reste à crédit' : 'Reste à payer' }}</span><span>{{ remaining() | fcfa }}</span></div>
          }
        </div>
        @if (remaining() > 0 && !customerId) {
          <p class="danger small-text">Pour une vente à crédit, choisissez d'abord le client.</p>
        }

        <button type="button" class="btn primary block big" [disabled]="!canCheckout()" (click)="checkout()">
          {{ busy() ? 'Enregistrement…' : 'Encaisser ' + (total() | fcfa) }}
        </button>
      </section>
    </div>

    @if (done(); as s) {
      <div class="modal-back">
        <div class="modal receipt" role="dialog" aria-label="Ticket de caisse">
          <div class="print-area">
            <div class="ticket-head">
              @if (brand.logo(); as src) { <img class="ticket-logo" [src]="src" alt="" /> }
              @if (brand.name(); as n) { <strong class="ticket-name">{{ n }}</strong> }
              @if (brand.slogan(); as sl) { <small class="ticket-slogan">{{ sl }}</small> }
            </div>
            <h2>{{ storeName() }}</h2>
            <p>Vente {{ s.number }}<br />{{ s.validatedAt ?? s.saleDate | dt }}</p>
            @if (s.customerName) { <p>Client : {{ s.customerName }}</p> }
            <table class="ticket">
              @for (l of s.lines; track l.id) {
                <tr><td>{{ l.productName }}<br /><span class="muted">{{ l.quantity | qty }} {{ l.unitSymbol }} × {{ l.unitPrice | fcfa }}</span></td><td class="num">{{ l.lineTotal | fcfa }}</td></tr>
              }
              @if (s.discountAmount > 0) { <tr><td>Remise</td><td class="num">− {{ s.discountAmount | fcfa }}</td></tr> }
              <tr class="grand"><td>Total</td><td class="num">{{ s.totalAmount | fcfa }}</td></tr>
              @for (p of s.payments; track $index) {
                @if (p.method === 'CASH' && lastChange() > 0) {
                  <tr><td>Espèces reçues</td><td class="num">{{ p.amount + lastChange() | fcfa }}</td></tr>
                  <tr><td>Monnaie rendue</td><td class="num">{{ lastChange() | fcfa }}</td></tr>
                } @else {
                  <tr><td>{{ p.method | label }}</td><td class="num">{{ p.amount | fcfa }}</td></tr>
                }
              }
              @if (s.remainingDue > 0) { <tr class="grand"><td>Reste dû</td><td class="num">{{ s.remainingDue | fcfa }}</td></tr> }
            </table>
            <p class="center ticket-foot">{{ brand.ticketMessage() ?? 'Merci de votre visite !' }}</p>
          </div>
          <div class="modal-actions no-print">
            <button type="button" class="btn" (click)="print()">Imprimer le ticket</button>
            <a class="btn" [routerLink]="['/ventes', s.id]">Voir la vente</a>
            <button type="button" class="btn primary" (click)="next()">Nouvelle vente</button>
          </div>
        </div>
      </div>
    }
  `,
})
export class PosPage {
  readonly auth = inject(Auth);
  private readonly api = inject(Api);
  private readonly refData = inject(RefData);
  readonly brand = inject(BrandingStore);
  private readonly notify = inject(Notify);
  readonly picker = viewChild<ProductPicker>('picker');
  readonly methods = PAYMENT_METHODS;

  readonly stores = signal<StoreLocation[]>([]);
  readonly storeId = signal<string | null>(null);
  readonly allRegisters = signal<CashRegister[]>([]);
  readonly registersLoaded = signal(false);
  readonly registerId = signal<string | null>(null);
  readonly customers = signal<Customer[]>([]);
  customerId: string | null = null;
  readonly customerSig = signal<string | null>(null);

  readonly cart = signal<CartLine[]>(readCart());
  readonly discount = signal(0);
  readonly payments = signal<PayLine[]>([{ method: 'CASH', amount: null, reference: '' }]);
  readonly busy = signal(false);
  readonly done = signal<Sale | null>(null);
  readonly lastChange = signal(0);

  readonly registers = computed(() => this.allRegisters().filter((r) => r.active && r.storeLocationId === this.storeId()));
  readonly sessionId = computed(() => this.registers().find((r) => r.id === this.registerId())?.openSessionId ?? null);
  readonly storeName = computed(() => this.stores().find((s) => s.id === this.storeId())?.name ?? '');
  readonly customer = computed(() => this.customers().find((c) => c.id === this.customerSig()) ?? null);

  readonly subtotal = computed(() => round2(this.cart().reduce((a, l) => a + this.lineTotal(l), 0)));
  readonly total = computed(() => Math.max(0, round2(this.subtotal() - this.discount())));
  /** Montants envoyés au serveur : les espèces sont plafonnées au reste dû, le surplus est la monnaie. */
  private readonly settled = computed(() => {
    let due = this.total();
    let change = 0;
    const lines: { method: string; amount: number; reference: string | null }[] = [];
    // les paiements électroniques d'abord, puis les espèces
    const ordered = [...this.payments()].sort((a, b) => (a.method === 'CASH' ? 1 : 0) - (b.method === 'CASH' ? 1 : 0));
    for (const p of ordered) {
      const given = round2(Number(p.amount) || 0);
      if (given <= 0) continue;
      const used = Math.min(given, due);
      if (p.method === 'CASH') change += round2(given - used);
      if (used > 0) lines.push({ method: p.method, amount: used, reference: p.reference || null });
      due = round2(due - used);
    }
    return { lines, change: round2(change), remaining: due };
  });
  readonly change = computed(() => this.settled().change);
  readonly remaining = computed(() => this.settled().remaining);
  readonly overpaidNonCash = computed(() => {
    const nonCash = this.payments().filter((p) => p.method !== 'CASH').reduce((a, p) => a + (Number(p.amount) || 0), 0);
    return nonCash > this.total() + 0.001;
  });
  readonly canCheckout = computed(
    () =>
      !this.busy() &&
      this.cart().length > 0 &&
      this.cart().every((l) => l.quantity > 0) &&
      this.discount() <= this.subtotal() &&
      !this.overpaidNonCash() &&
      (this.remaining() === 0 || this.customerSig() !== null) &&
      (!this.settled().lines.some((p) => p.method === 'CASH') || this.sessionId() !== null),
  );

  constructor() {
    effect(() => localStorage.setItem(CART_KEY, JSON.stringify(this.cart())));
    this.refData.storeLocations().subscribe({
      next: (list) => {
        const active = list.filter((s) => s.active);
        this.stores.set(active);
        const saved = localStorage.getItem('fasogestion.pos.store');
        this.setStore(active.find((s) => s.id === saved)?.id ?? active[0]?.id ?? null);
      },
      error: (e) => this.notify.error(e),
    });
    this.loadRegisters();
    this.api.get<Customer[]>('/customers').subscribe({
      next: (c) => this.customers.set(c.filter((x) => x.active)),
      error: () => undefined,
    });
  }

  setStore(id: string | null): void {
    this.storeId.set(id);
    if (id) localStorage.setItem('fasogestion.pos.store', id);
    this.pickRegister();
  }

  private loadRegisters(): void {
    this.refData.cashRegisters().subscribe({
      next: (r) => {
        this.allRegisters.set(r);
        this.registersLoaded.set(true);
        this.pickRegister();
      },
      error: () => this.registersLoaded.set(true),
    });
  }

  private pickRegister(): void {
    const regs = this.registers();
    if (!regs.some((r) => r.id === this.registerId())) {
      this.registerId.set((regs.find((r) => r.openSessionId) ?? regs[0])?.id ?? null);
    }
  }

  onCustomer(): void {
    this.customerSig.set(this.customerId);
    // l'encours n'est calculé que sur la fiche du client
    if (this.customerId) {
      this.api.get<Customer>('/customers/' + this.customerId).subscribe({
        next: (c) => this.customers.update((list) => list.map((x) => (x.id === c.id ? c : x))),
        error: () => undefined,
      });
    }
  }

  // ------------------------------------------------------------ panier

  add(p: Product): void {
    const base = p.packagings.find((x) => x.baseUnit && x.active) ?? p.packagings.find((x) => x.active);
    if (!base) {
      this.notify.error(`« ${p.name} » n'a aucun conditionnement actif.`);
      return;
    }
    const list = [...this.cart()];
    const i = list.findIndex((l) => l.productId === p.id && l.productUnitId === base.id);
    if (i >= 0) list[i] = { ...list[i], quantity: list[i].quantity + 1 };
    else
      list.push({
        productId: p.id,
        name: p.name,
        packagings: p.packagings,
        productUnitId: base.id,
        quantity: 1,
        unitPrice: base.sellingPrice,
        stockBase: p.quantityOnHand,
        trackStock: p.trackStock,
      });
    this.cart.set(list);
  }

  lineTotal(l: CartLine): number {
    return round2((Number(l.quantity) || 0) * (Number(l.unitPrice) || 0));
  }

  overStock(l: CartLine): boolean {
    if (!l.trackStock) return false;
    const used = this.cart()
      .filter((x) => x.productId === l.productId)
      .reduce((a, x) => a + x.quantity * (x.packagings.find((p) => p.id === x.productUnitId)?.conversionFactor ?? 1), 0);
    return used > l.stockBase + 1e-9;
  }

  private patch(i: number, change: Partial<CartLine>): void {
    this.cart.update((list) => list.map((l, j) => (j === i ? { ...l, ...change } : l)));
  }

  changeUnit(i: number, unitId: string): void {
    const pk = this.cart()[i].packagings.find((p) => p.id === unitId);
    if (pk) this.patch(i, { productUnitId: unitId, unitPrice: pk.sellingPrice });
  }

  setQty(i: number, v: number | string): void {
    this.patch(i, { quantity: Math.max(0, Number(v) || 0) });
  }

  bump(i: number, d: number): void {
    const q = round2(this.cart()[i].quantity + d);
    if (q <= 0) this.remove(i);
    else this.patch(i, { quantity: q });
  }

  setPrice(i: number, v: number | string): void {
    this.patch(i, { unitPrice: Math.max(0, Number(v) || 0) });
  }

  remove(i: number): void {
    this.cart.update((list) => list.filter((_, j) => j !== i));
  }

  clear(): void {
    if (this.cart().length && !confirm('Vider le panier ?')) return;
    this.reset();
  }

  // ------------------------------------------------------------ reglements

  setPay(i: number, field: keyof PayLine, v: string | number | null): void {
    this.payments.update((list) => list.map((p, j) => (j === i ? { ...p, [field]: field === 'amount' ? (v === '' || v === null ? null : Number(v)) : v } : p)));
  }

  addPay(): void {
    const used = this.payments().map((p) => p.method);
    const method = this.methods.find((m) => !used.includes(m.code))?.code ?? 'OTHER';
    this.payments.update((l) => [...l, { method, amount: null, reference: '' }]);
  }

  removePay(i: number): void {
    this.payments.update((l) => l.filter((_, j) => j !== i));
  }

  /** Remplit le dernier mode avec ce qui reste à payer. */
  exact(): void {
    const list = this.payments();
    const others = list.slice(0, -1).reduce((a, p) => a + (Number(p.amount) || 0), 0);
    this.setPay(list.length - 1, 'amount', Math.max(0, round2(this.total() - others)));
  }

  checkout(): void {
    const store = this.stores().find((s) => s.id === this.storeId());
    if (!store) {
      this.notify.error('Aucune boutique accessible.');
      return;
    }
    const pay = this.settled();
    const body = {
      sale: {
        storeLocationId: store.id,
        customerId: this.customerSig(),
        discountAmount: this.discount() || 0,
        lines: this.cart().map((l) => ({ productUnitId: l.productUnitId, quantity: l.quantity, unitPrice: l.unitPrice })),
      },
      cashSessionId: pay.lines.some((p) => p.method === 'CASH') ? this.sessionId() : null,
      payments: pay.lines,
    };
    this.busy.set(true);
    this.api.post<Sale>('/sales/counter', body).subscribe({
      next: (sale) => {
        this.busy.set(false);
        this.lastChange.set(pay.change);
        this.done.set(sale);
        this.reset();
      },
      error: (e) => {
        this.busy.set(false);
        this.notify.error(e);
      },
    });
  }

  print(): void {
    window.print();
  }

  next(): void {
    this.done.set(null);
    setTimeout(() => this.picker()?.focus());
  }

  private reset(): void {
    this.cart.set([]);
    this.discount.set(0);
    this.customerId = null;
    this.customerSig.set(null);
    this.payments.set([{ method: 'CASH', amount: null, reference: '' }]);
  }
}

function readCart(): CartLine[] {
  try {
    return JSON.parse(localStorage.getItem(CART_KEY) ?? '[]') as CartLine[];
  } catch {
    return [];
  }
}
