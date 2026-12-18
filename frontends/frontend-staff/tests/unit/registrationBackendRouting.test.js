import { describe, expect, it } from 'vitest';
import fs from 'node:fs';

function read(path) {
  return fs.readFileSync(path, 'utf8');
}

describe('unified gateway backend routing', () => {
  it('routes all staff prefixes (/api, /registration-api, /registration-ai, /medical-exam) through cloud-gateway :9000', () => {
    const source = read('vite.config.js');

    expect(source).toContain("'/api'");
    expect(source).toContain("'/registration-api'");
    expect(source).toContain("'/registration-ai'");
    expect(source).toContain("'/medical-exam'");
    expect(source).toContain("target: 'http://127.0.0.1:9000'");
  });
});
