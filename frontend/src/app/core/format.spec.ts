import { dayStart, fcfa, label, qty, round2 } from './format';

describe('formats', () => {
  it('affiche les montants en FCFA sans centimes inutiles', () => {
    expect(fcfa(12500)).toBe('12 500 FCFA');
    expect(fcfa(0)).toBe('0 FCFA');
    expect(fcfa(1083.33)).toBe('1 083,33 FCFA');
    expect(fcfa(null)).toBe('');
  });

  it('affiche les quantités avec trois décimales au plus', () => {
    expect(qty(2.5)).toBe('2,5');
    expect(qty(1234)).toBe('1 234');
  });

  it('arrondit au centime comme la base', () => {
    expect(round2(0.1 + 0.2)).toBe(0.3);
    expect(round2(3 * 1083.335)).toBe(3250.01);
  });

  it('traduit les statuts', () => {
    expect(label('PARTIALLY_RECEIVED')).toBe('Reçu en partie');
    expect(label('ORANGE_MONEY')).toBe('Orange Money');
    expect(label('INCONNU')).toBe('INCONNU');
  });

  it('donne le début de journée en heure locale', () => {
    expect(new Date(dayStart('2026-12-16')!).getHours()).toBe(0);
    expect(dayStart('')).toBeNull();
  });
});
