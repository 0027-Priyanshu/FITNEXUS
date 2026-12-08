import http from 'k6/http';
import { check, sleep } from 'k6';
import { Trend, Rate } from 'k6/metrics';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const TARGET_MODE = __ENV.TARGET_MODE || 'optimized'; // 'baseline' | 'optimized'
const RUN_TAG = __ENV.RUN_TAG || (TARGET_MODE === 'baseline' ? 'b' : 'o');

const txReqDuration = new Trend('mixed_tx_req_ms', true);
const rptReqDuration = new Trend('mixed_rpt_req_ms', true);
const txFailRate = new Rate('mixed_tx_fail_rate');
const rptFailRate = new Rate('mixed_rpt_fail_rate');

export const options = {
  scenarios: {
    transactional_ops: {
      executor: 'ramping-vus',
      exec: 'runTransactional',
      startVUs: 5,
      stages: [
        { duration: '15s', target: 10 },
        { duration: '25s', target: 20 },
        { duration: '5s', target: 0 },
      ],
    },
    reporting_queries: {
      executor: 'ramping-vus',
      exec: 'runReporting',
      startVUs: 5,
      stages: [
        { duration: '15s', target: 15 },
        { duration: '25s', target: 35 },
        { duration: '5s', target: 0 },
      ],
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.05'],
  },
};

const JSON_HEADERS = { 'Content-Type': 'application/json' };
const START_DATE = '2026-06-07';
const END_DATE = '2026-12-07';

export function runTransactional() {
  const locId = ((__VU + __ITER) % 12) + 1;
  const listRes = http.get(`${BASE_URL}/api/v1/operations/members?locationId=${locId}&page=0&size=20`, {
    tags: { workload: 'tx_read' },
  });
  txReqDuration.add(listRes.timings.duration);
  let ok = check(listRes, { 'tx list 200': (r) => r.status === 200 });

  const uniq = `${RUN_TAG}${__VU}_${__ITER}`;
  const phoneSuffix = String(100000000 + ((__VU * 100000 + __ITER) % 899999999));

  const regRes = http.post(
    `${BASE_URL}/api/v1/operations/members`,
    JSON.stringify({
      homeLocationId: locId,
      memberCode: `MX-${uniq}`,
      fullName: `Mixed User ${__VU}-${__ITER}`,
      email: `mx.${uniq}@fitnexus.in`,
      phone: `+919${phoneSuffix}`,
      gender: 'FEMALE',
      dateOfBirth: '1994-04-20',
      joinedDate: '2026-12-07',
    }),
    { headers: JSON_HEADERS, tags: { workload: 'tx_write_member' } }
  );
  txReqDuration.add(regRes.timings.duration);
  ok = ok && check(regRes, { 'tx member 201': (r) => r.status === 201 });

  if (regRes.status === 201) {
    const memberId = regRes.json('data.id');
    const subRes = http.post(
      `${BASE_URL}/api/v1/operations/memberships/subscriptions`,
      JSON.stringify({
        memberId: memberId,
        planId: 2,
        locationId: locId,
        startDate: '2026-12-07',
        autoRenew: false,
        agreedPriceInr: 6499.00,
      }),
      { headers: JSON_HEADERS, tags: { workload: 'tx_write_sub' } }
    );
    txReqDuration.add(subRes.timings.duration);
    ok = ok && check(subRes, { 'tx sub 201': (r) => r.status === 201 });

    if (subRes.status === 201) {
      const payRes = http.post(
        `${BASE_URL}/api/v1/operations/payments`,
        JSON.stringify({
          subscriptionId: subRes.json('data.id'),
          paymentReference: `MXPAY-${uniq}`.slice(0, 64),
          grossAmountInr: 6499.00,
          taxAmountInr: 991.37,
          discountAmountInr: 0.00,
          paymentMode: 'CARD',
          paymentStatus: 'CAPTURED',
        }),
        { headers: JSON_HEADERS, tags: { workload: 'tx_write_pay' } }
      );
      txReqDuration.add(payRes.timings.duration);
      ok = ok && check(payRes, { 'tx pay 201': (r) => r.status === 201 });
    }
  }

  txFailRate.add(!ok);
  sleep(0.1);
}

export function runReporting() {
  const prefix = TARGET_MODE === 'baseline' ? '/api/v1/benchmark/baseline' : '/api/v1/reports';
  const roll = __ITER % 3;
  let res;

  if (roll === 0) {
    res = http.get(
      `${BASE_URL}${prefix}/revenue?startDate=${START_DATE}&endDate=${END_DATE}&groupBy=DAY&page=0&size=50`,
      { tags: { workload: 'rpt_revenue' } }
    );
  } else if (roll === 1) {
    res = http.get(
      `${BASE_URL}${prefix}/memberships?startDate=${START_DATE}&endDate=${END_DATE}`,
      { tags: { workload: 'rpt_memberships' } }
    );
  } else {
    res = http.get(
      `${BASE_URL}${prefix}/attendance?startDate=${START_DATE}&endDate=${END_DATE}`,
      { tags: { workload: 'rpt_attendance' } }
    );
  }

  rptReqDuration.add(res.timings.duration);
  const ok = check(res, {
    'rpt status 200': (r) => r.status === 200,
    'rpt success true': (r) => r.json('success') === true,
  });
  rptFailRate.add(!ok);
  sleep(0.1);
}
