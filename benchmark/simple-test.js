import http from 'k6/http';
import { check, sleep } from 'k6';
import { Trend } from 'k6/metrics';

// Custom latency metrics
const reactiveLatency = new Trend('reactive_latency', true);
const vthreadsLatency = new Trend('vthreads_latency', true);

// Configuration
const REACTIVE_URL = __ENV.REACTIVE_URL || 'http://localhost:8081';
const VTHREADS_URL = __ENV.VTHREADS_URL || 'http://localhost:8082';

export const options = {
  stages: [
    { duration: '10s', target: 20 },   // Ramp up
    { duration: '30s', target: 50 },   // Steady load
    { duration: '10s', target: 0 },    // Ramp down
  ],
  // Realistic thresholds accounting for weather service delays (100-500ms)
  thresholds: {
    http_req_duration: ['p(95)<2000'],
    reactive_latency: ['p(95)<2500'],
    vthreads_latency: ['p(95)<1500'],
  },
};

const sensors = ['t-1', 't-2', 't-3', 't-4', 't-5', 't-6'];

function postReading(baseUrl, latencyMetric) {
  const payload = JSON.stringify({
    sensorId: sensors[Math.floor(Math.random() * sensors.length)],
    temperature: parseFloat((18 + Math.random() * 12).toFixed(1)),
    timestamp: new Date().toISOString(),
  });

  const start = Date.now();
  const res = http.post(`${baseUrl}/api/readings`, payload, {
    headers: { 'Content-Type': 'application/json' },
  });
  latencyMetric.add(Date.now() - start);

  check(res, { 'status is 200': (r) => r.status === 200 });
}

export default function () {
  postReading(REACTIVE_URL, reactiveLatency);
  postReading(VTHREADS_URL, vthreadsLatency);
  sleep(0.05);
}

export function handleSummary(data) {
  const r = data.metrics.reactive_latency?.values || {};
  const v = data.metrics.vthreads_latency?.values || {};

  console.log('\n┌─────────────────────────────────────────────────────────┐');
  console.log('│               QUICK BENCHMARK RESULTS                   │');
  console.log('├─────────────────────────────────────────────────────────┤');
  console.log(`│  Metric          Reactive        VThreads       Winner  │`);
  console.log('├─────────────────────────────────────────────────────────┤');

  ['avg', 'p(50)', 'p(95)', 'p(99)'].forEach(m => {
    const rv = r[m] || 0;
    const vv = v[m] || 0;
    const winner = rv < vv ? 'Reactive' : (vv < rv ? 'VThreads' : 'Tie');
    const label = m.replace('p(', 'P').replace(')', '');
    console.log(`│  ${label.padEnd(14)} ${rv.toFixed(2).padStart(8)}ms    ${vv.toFixed(2).padStart(8)}ms    ${winner.padEnd(8)} │`);
  });

  console.log('└─────────────────────────────────────────────────────────┘\n');

  return { stdout: '' };
}
