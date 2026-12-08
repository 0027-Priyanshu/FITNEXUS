import http from 'k6/http';
import { check, sleep } from 'k6';
import { Trend, Rate } from 'k6/metrics';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const txWriteDuration = new Trend('tx_write_flow_ms', true);
const txReadDuration = new Trend('tx_read_ms', true);
const txFailRate = new Rate('tx_check_fail_rate');

export const options = {
  stages: [
    { duration: '10s', target: 5 },
    { duration: '20s', target: 15 },
    { duration: '10s', target: 0 },
  ],
  thresholds: {
    http_req_failed: ['rate<0.02'],
  },
};

const JSON_HEADERS = { 'Content-Type': 'application/json' };
const RUN_TAG = __ENV.RUN_TAG || 'tx';

export default function () {
  const locId = ((__VU + __ITER) % 12) + 1;

  // Read operations
  const membersRes = http.get(`${BASE_URL}/api/v1/operations/members?locationId=${locId}&page=0&size=20`);
  txReadDuration.add(membersRes.timings.duration);
  const plansRes = http.get(`${BASE_URL}/api/v1/operations/memberships/plans`);
  txReadDuration.add(plansRes.timings.duration);

  const okRead = check(membersRes, { 'members 200': (r) => r.status === 200 }) &&
                 check(plansRes, { 'plans 200': (r) => r.status === 200 });

  // Write flow on alternate iterations: register member -> assign subscription -> record payment -> floor check-in/out
  let okWrite = true;
  if (__ITER % 2 === 0) {
    const start = Date.now();
    const uniq = `${RUN_TAG}${__VU}_${__ITER}`;
    const phoneSuffix = String(100000000 + ((__VU * 100000 + __ITER) % 899999999));

    const regRes = http.post(
      `${BASE_URL}/api/v1/operations/members`,
      JSON.stringify({
        homeLocationId: locId,
        memberCode: `K6-${uniq}`,
        fullName: `Load User ${__VU}-${__ITER}`,
        email: `k6.${uniq}@fitnexus.in`,
        phone: `+919${phoneSuffix}`,
        gender: __ITER % 2 === 0 ? 'MALE' : 'FEMALE',
        dateOfBirth: '1995-06-15',
        joinedDate: '2026-12-07',
      }),
      { headers: JSON_HEADERS }
    );
    okWrite = okWrite && check(regRes, { 'member created 201': (r) => r.status === 201 });

    if (regRes.status === 201) {
      const memberId = regRes.json('data.id');
      const subRes = http.post(
        `${BASE_URL}/api/v1/operations/memberships/subscriptions`,
        JSON.stringify({
          memberId: memberId,
          planId: 1,
          locationId: locId,
          startDate: '2026-12-07',
          autoRenew: true,
          agreedPriceInr: 2499.00,
        }),
        { headers: JSON_HEADERS }
      );
      okWrite = okWrite && check(subRes, { 'sub created 201': (r) => r.status === 201 });

      if (subRes.status === 201) {
        const subId = subRes.json('data.id');
        const payRes = http.post(
          `${BASE_URL}/api/v1/operations/payments`,
          JSON.stringify({
            subscriptionId: subId,
            paymentReference: `K6PAY-${uniq}`.slice(0, 64),
            grossAmountInr: 2499.00,
            taxAmountInr: 381.20,
            discountAmountInr: 0.00,
            paymentMode: 'UPI',
            paymentStatus: 'CAPTURED',
          }),
          { headers: JSON_HEADERS }
        );
        okWrite = okWrite && check(payRes, { 'payment created 201': (r) => r.status === 201 });
      }

      const chkRes = http.post(
        `${BASE_URL}/api/v1/operations/attendance/check-ins`,
        JSON.stringify({
          memberId: memberId,
          locationId: locId,
          attendanceType: 'GYM_FLOOR',
        }),
        { headers: JSON_HEADERS }
      );
      okWrite = okWrite && check(chkRes, { 'checkin 201': (r) => r.status === 201 });
      if (chkRes.status === 201) {
        const attId = chkRes.json('data.id');
        const outRes = http.post(`${BASE_URL}/api/v1/operations/attendance/check-ins/${attId}/checkout`, null);
        okWrite = okWrite && check(outRes, { 'checkout 200': (r) => r.status === 200 });
      }
    }
    txWriteDuration.add(Date.now() - start);
  }

  txFailRate.add(!(okRead && okWrite));
  sleep(0.15);
}
