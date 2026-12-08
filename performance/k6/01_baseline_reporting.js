import http from 'k6/http';
import { check, sleep } from 'k6';
import { Trend, Rate } from 'k6/metrics';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const revDuration = new Trend('baseline_revenue_ms', true);
const memDuration = new Trend('baseline_memberships_ms', true);
const attDuration = new Trend('baseline_attendance_ms', true);
const reportFailRate = new Rate('report_check_fail_rate');

export const options = {
  stages: [
    { duration: '10s', target: 5 },
    { duration: '15s', target: 10 },
    { duration: '20s', target: 25 },
    { duration: '20s', target: 50 },
    { duration: '5s', target: 0 },
  ],
  thresholds: {
    http_req_failed: ['rate<0.05'],
  },
};

const START_DATE = '2026-06-07';
const END_DATE = '2026-12-07';
const GROUP_BYS = ['DAY', 'MONTH', 'LOCATION'];
const CATEGORIES = ['', 'YOGA', 'GYM'];

export default function () {
  const iter = __ITER;
  const locFilter = iter % 4 === 0 ? `&locationId=${(iter % 12) + 1}` : '';
  const roll = iter % 3;

  if (roll === 0) {
    const groupBy = GROUP_BYS[iter % GROUP_BYS.length];
    const res = http.get(
      `${BASE_URL}/api/v1/benchmark/baseline/revenue?startDate=${START_DATE}&endDate=${END_DATE}&groupBy=${groupBy}&page=0&size=50${locFilter}`,
      { tags: { endpoint: 'revenue' } }
    );
    revDuration.add(res.timings.duration);
    const ok = check(res, {
      'revenue status 200': (r) => r.status === 200,
      'revenue success true': (r) => r.json('success') === true,
    });
    reportFailRate.add(!ok);
  } else if (roll === 1) {
    const res = http.get(
      `${BASE_URL}/api/v1/benchmark/baseline/memberships?startDate=${START_DATE}&endDate=${END_DATE}${locFilter}`,
      { tags: { endpoint: 'memberships' } }
    );
    memDuration.add(res.timings.duration);
    const ok = check(res, {
      'memberships status 200': (r) => r.status === 200,
      'memberships success true': (r) => r.json('success') === true,
    });
    reportFailRate.add(!ok);
  } else {
    const cat = CATEGORIES[iter % CATEGORIES.length];
    const catParam = cat ? `&category=${cat}` : '';
    const res = http.get(
      `${BASE_URL}/api/v1/benchmark/baseline/attendance?startDate=${START_DATE}&endDate=${END_DATE}${locFilter}${catParam}`,
      { tags: { endpoint: 'attendance' } }
    );
    attDuration.add(res.timings.duration);
    const ok = check(res, {
      'attendance status 200': (r) => r.status === 200,
      'attendance success true': (r) => r.json('success') === true,
    });
    reportFailRate.add(!ok);
  }

  sleep(0.1);
}
