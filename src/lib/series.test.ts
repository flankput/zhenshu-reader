import { describe, expect, it } from 'vitest';
import { computeSeriesKey, matchTargetBook, parseSeriesFileName } from './series';

const EXPECTED_STAR_SEA_KEY = 'series:d49f3746bbcc98eb';

describe('series title parser cross-platform vectors', () => {
  it.each([
    ['星海纪元 第1-3章.docx', '星海纪元', '第1-3章', false],
    ['星海纪元_02.txt', '星海纪元', '02', false],
    ['星海纪元（番外一）.md', '星海纪元', '番外一', false],
    ['《星海纪元》-Part 2.pdf', '星海纪元', 'Part 2', false],
    ['星海纪元-上.txt', '星海纪元', '上', false],
    ['三体.txt', '三体', '', false],
    ['第6-10章.docx', '', '第6-10章', true],
    ['03.txt', '', '03', true],
  ])('parses %s consistently', (input, baseTitle, segmentLabel, isPureSegmentName) => {
    const parsed = parseSeriesFileName(input);
    expect(parsed.baseTitle).toBe(baseTitle);
    expect(parsed.segmentLabel).toBe(segmentLabel);
    expect(parsed.isPureSegmentName).toBe(isPureSegmentName);
    if (baseTitle === '星海纪元') {
      expect(parsed.seriesKey).toBe(EXPECTED_STAR_SEA_KEY);
    }
    if (isPureSegmentName) {
      expect(parsed.seriesKey).toBe('');
    }
  });

  it('matches EXACT, AMBIGUOUS and NONE confidence tiers', () => {
    const candidates = [
      { id: 'b1', title: '星海纪元', seriesKey: EXPECTED_STAR_SEA_KEY },
      { id: 'b2', title: '三体全集', seriesKey: computeSeriesKey('三体全集') },
    ];
    expect(matchTargetBook(parseSeriesFileName('星海纪元 第4-6章.txt'), candidates)).toMatchObject({
      confidence: 'EXACT',
      targetBookId: 'b1',
    });
    expect(matchTargetBook(parseSeriesFileName('第6-10章.docx'), candidates).confidence).toBe('AMBIGUOUS');
    expect(matchTargetBook(parseSeriesFileName('三体.txt'), candidates)).toMatchObject({
      confidence: 'AMBIGUOUS',
      candidates: [{ id: 'b2', title: '三体全集' }],
    });
    expect(matchTargetBook(parseSeriesFileName('未知新书.txt'), candidates).confidence).toBe('NONE');
  });
});
