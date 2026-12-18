import { accentPalette, accentProblem, applyBranding, brandPalette, contrast, primaryProblem } from './branding';

const dist = (a: string, b: string) => {
  const p = (h: string) => [1, 3, 5].map((i) => parseInt(h.slice(i, i + 2), 16));
  const [x, y] = [p(a), p(b)];
  return Math.max(...x.map((v, i) => Math.abs(v - y[i])));
};

describe('personnalisation', () => {
  it("retrouve à peu près la palette FasoGestion à partir de l'émeraude", () => {
    const p = brandPalette('#059669');
    expect(p['--brand-600']).toBe('#059669');
    expect(dist(p['--brand-500'], '#10b981')).toBeLessThan(24);
    expect(dist(p['--brand-700'], '#047857')).toBeLessThan(10);
    expect(dist(p['--brand-800'], '#065f46')).toBeLessThan(10);
    expect(dist(p['--brand-night-1'], '#0d3b2a')).toBeLessThan(12);
    const a = accentPalette('#f59e0b');
    expect(dist(a['--gold-soft'], '#fbbf24')).toBeLessThan(24);
  });

  it('refuse les couleurs illisibles, comme le serveur', () => {
    expect(primaryProblem('#059669')).toBeNull();
    expect(primaryProblem('#a7f3d0')).toContain('Trop claire');
    expect(primaryProblem('vert')).toContain('#RRGGBB');
    expect(accentProblem('#f59e0b')).toBeNull();
    expect(accentProblem('#1e293b')).toContain('Trop foncée');
    expect(contrast('#ffffff', '#000000')).toBeCloseTo(21, 0);
  });

  it("sans personnalisation, n'ajoute aucune règle de style", () => {
    applyBranding({ primaryColor: '#1d4ed8' });
    expect(document.getElementById('fg-branding')?.textContent).toContain('--brand-600: #1d4ed8');
    applyBranding(null);
    expect(document.getElementById('fg-branding')).toBeNull();
    expect(document.title).toBe('FasoGestion');
  });
});
