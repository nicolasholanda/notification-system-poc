import http from 'k6/http';
import { check, fail, sleep } from 'k6';
import { Counter, Trend } from 'k6/metrics';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const RECIPIENTS = Number(__ENV.RECIPIENTS || 200);
const DRAIN_TIMEOUT = Number(__ENV.DRAIN_TIMEOUT || 120);

const fanoutDuration = new Trend('fanout_duration', true);
const attemptsCreated = new Counter('attempts_created');

export const options = {
  scenarios: {
    burst: {
      executor: 'shared-iterations',
      vus: 40,
      iterations: RECIPIENTS,
      maxDuration: '2m',
    },
  },
  thresholds: {
    fanout_duration: ['p(95)<250'],
    checks: ['rate>0.99'],
  },
};

export function setup() {
  const recipients = [];

  for (let i = 0; i < RECIPIENTS; i++) {
    const recipient = `fanout-${i}`;
    const channels = [
      ['EMAIL', `${recipient}@example.com`],
      ['SMS', `+5511${String(900000000 + i)}`],
      ['PUSH', `device-token-${recipient}-abcdefgh`],
    ];

    let registered = 0;
    for (const [channel, destination] of channels) {
      const res = http.put(
        `${BASE_URL}/api/v1/recipients/${recipient}/preferences/${channel}`,
        JSON.stringify({ destination, enabled: true }),
        { headers: { 'Content-Type': 'application/json' } },
      );
      if (res.status === 200) {
        registered++;
      }
    }

    if (registered === channels.length) {
      recipients.push(recipient);
    }
  }

  if (recipients.length === 0) {
    fail('setup could not register any recipient, is the app running?');
  }

  console.log(`seeded ${recipients.length} recipients on 3 channels each`);
  return { recipients };
}

export default function (data) {
  const recipient = data.recipients[__ITER % data.recipients.length];

  const res = http.post(
    `${BASE_URL}/api/v1/notifications`,
    JSON.stringify({
      recipientId: recipient,
      eventType: 'BROADCAST',
      title: 'Service announcement',
      body: 'Every enabled channel should receive this.',
    }),
    { headers: { 'Content-Type': 'application/json' } },
  );

  fanoutDuration.add(res.timings.duration);

  const accepted = res.status === 202;
  if (accepted) {
    attemptsCreated.add(res.json('attempts').length);
  }

  check(res, {
    'accepted for delivery': () => accepted,
    'fanned out to three channels': (r) => !accepted || r.json('attempts').length === 3,
  });
}

export function teardown() {
  let waited = 0;

  while (waited < DRAIN_TIMEOUT) {
    const res = http.get(`${BASE_URL}/api/v1/notifications/stats`);
    if (res.status === 200 && res.json('pendingOutbox') === 0) {
      console.log(`outbox drained after ~${waited}s`);
      return;
    }
    sleep(2);
    waited += 2;
  }

  console.log(`outbox still had a backlog after ${DRAIN_TIMEOUT}s`);
}
