import http from 'k6/http';
import { check, fail } from 'k6';
import { Trend } from 'k6/metrics';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const RECIPIENTS = Number(__ENV.RECIPIENTS || 50);

const ingestDuration = new Trend('ingest_duration', true);
const outboxDepth = new Trend('outbox_depth');

export const options = {
  scenarios: {
    steady_ingest: {
      executor: 'constant-arrival-rate',
      rate: 200,
      timeUnit: '1s',
      duration: '60s',
      preAllocatedVUs: 50,
      maxVUs: 200,
    },
  },
  thresholds: {
    ingest_duration: ['p(95)<150', 'p(99)<400'],
    http_req_failed: ['rate<0.01'],
    checks: ['rate>0.99'],
  },
};

export function setup() {
  const recipients = [];

  for (let i = 0; i < RECIPIENTS; i++) {
    const recipient = `load-${i}`;
    const email = http.put(
      `${BASE_URL}/api/v1/recipients/${recipient}/preferences/EMAIL`,
      JSON.stringify({ destination: `${recipient}@example.com`, enabled: true }),
      { headers: { 'Content-Type': 'application/json' } },
    );
    const sms = http.put(
      `${BASE_URL}/api/v1/recipients/${recipient}/preferences/SMS`,
      JSON.stringify({ destination: `+5511${String(900000000 + i)}`, enabled: true }),
      { headers: { 'Content-Type': 'application/json' } },
    );

    if (email.status === 200 && sms.status === 200) {
      recipients.push(recipient);
    }
  }

  if (recipients.length === 0) {
    fail('setup could not register any recipient, is the app running?');
  }

  return { recipients };
}

export default function (data) {
  const recipient = data.recipients[Math.floor(Math.random() * data.recipients.length)];

  const res = http.post(
    `${BASE_URL}/api/v1/notifications`,
    JSON.stringify({
      recipientId: recipient,
      eventType: 'ORDER_SHIPPED',
      title: 'Your order shipped',
      body: `Tracking BR${__VU}${__ITER}`,
    }),
    { headers: { 'Content-Type': 'application/json' } },
  );

  ingestDuration.add(res.timings.duration);

  check(res, {
    'accepted for delivery': (r) => r.status === 202,
    'returns the attempts it fanned out to': (r) =>
      r.status !== 202 || r.json('attempts').length > 0,
  });
}

export function teardown() {
  const res = http.get(`${BASE_URL}/api/v1/notifications/stats`);
  if (res.status === 200) {
    outboxDepth.add(res.json('pendingOutbox'));
    console.log(`outbox backlog right after the run: ${res.json('pendingOutbox')}`);
  }
}
