import { describe, it, expect } from 'vitest';
import { csvField } from '../src/csv-field';

describe('csvField', () => {
  const cases: [string, string][] = [
    ['No.1,左', 'No.1，左'],
    [',,', '，，'],
    ['甲\r\n乙\n丙\r丁', '甲 乙 丙 丁'],
    ['"甲","乙"', '"甲"，"乙"'],
    ['No.1，左、右', 'No.1，左、右'],
    ['', ''],
  ];
  for (const [raw, kept] of cases) {
    it(JSON.stringify(raw), () => {
      expect(csvField(raw)).toBe(kept);
      expect(`a,${csvField(raw)},b`.split(/\r?\n|,/)).toHaveLength(3);
    });
  }
});
