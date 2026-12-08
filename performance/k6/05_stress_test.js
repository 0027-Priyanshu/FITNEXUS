import http from 'k6/http';
import { check, sleep } from 'k6';
import { Trend, Rate } from 'k6/metrics';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const TARGET_MODE = __ENV.TARGET_MODE || 'optimized'; // 'baseline' | 'optimized'
const stressDuration = new Trend('stress_report_ms', true);
const stressFailRate = new Rate('stress_fail_rate');

export const options = {
  stages: [
    { duration: '10s', target: 10 },
    { duration: '15s', target: 25 },
    { duration: '15s', target: 50 },
    { duration: '20s', target: 100 },
    { duration: '5s', target: 0 },
  ],
};

const START_DATE = '2026-06-07';
const END_DATE = '2026-12-07';

export default function () {
  const prefix = TARGET_MODE === 'baseline' ? '/api/v1/benchmark/baseline' : '/api/v1/reports';
  const roll = __ITER % 3;
  let url;
  if (roll === 0) {
    url = `${BASE_URL}${prefix}/revenue?startDate=${START_DATE}&endDate=${END_DATE}&groupBy=MONTH&page=0&size=50`;
  } else if (roll === 1) {
    url = `${BASE_URL}${prefix}/memberships?startDate=${START_DATE}&endDate=${END_DATE}`;
  } else {
    url = `${BASE_URL}${prefix}/attendance?startDate=${START_DATE}&endDate=${END_DATE}`;
  }

  const res = http.get(url, { timeout: '15s' });
  stressDuration.add(res.timings.duration);
  const ok = check(res, {
    'stress status 200': (r) => r.status === 200,
    'stress success true': (r) => r.status === 200 && r.json('success') === true,
  });
  stressFailRate.add(!ok);
  sleep(0.05);
}
