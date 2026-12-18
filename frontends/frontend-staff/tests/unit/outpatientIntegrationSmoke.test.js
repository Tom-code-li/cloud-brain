import { describe, expect, it } from 'vitest';
import fs from 'node:fs';

describe('outpatient integration smoke', () => {
  it('routes file still exposes outpatient detail routes and multi-role routes', () => {
    const routesIndex = fs.readFileSync('src/router/routes.js', 'utf8');
    const outpatientMod = fs.readFileSync('src/router/modules/outpatient.js', 'utf8');
    const registrationMod = fs.readFileSync('src/router/modules/registration.js', 'utf8');
    const pharmacyMod = fs.readFileSync('src/router/modules/pharmacy.js', 'utf8');
    const combined = [routesIndex, outpatientMod, registrationMod, pharmacyMod].join('\n');

    expect(routesIndex).toContain('outpatientRoutes');
    expect(combined).toContain("path: 'ai-report-detail'");
    expect(combined).toContain("path: 'registration/dashboard'");
    expect(combined).toContain("path: 'pharmacy/dispatch'");
  });

  it('global styles include encounter tabs and request detail styles needed by the merged views', () => {
    const source = fs.readFileSync('src/styles/global.css', 'utf8');
    expect(source).toContain('.encounter-tabs');
    expect(source).toContain('.request-workspace-grid');
    expect(source).toContain('.ai-report-page');
    expect(source).toContain('.request-detail-meta');
  });
});
