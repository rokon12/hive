import http from 'k6/http';
import { check, sleep } from 'k6';
import { Rate, Trend } from 'k6/metrics';

// Custom metrics
const errorRate = new Rate('errors');
const reactiveLatency = new Trend('reactive_latency', true);
const vthreadsLatency = new Trend('vthreads_latency', true);

// Configuration
const REACTIVE_URL = __ENV.REACTIVE_URL || 'http://localhost:8081';
const VTHREADS_URL = __ENV.VTHREADS_URL || 'http://localhost:8082';

// Test scenarios
export const options = {
  scenarios: {
    // Warm-up phase
    warmup: {
      executor: 'constant-vus',
      vus: 10,
      duration: '30s',
      startTime: '0s',
      tags: { scenario: 'warmup' },
    },
    // Throughput test - ramp up to find max capacity
    throughput: {
      executor: 'ramping-vus',
      startVUs: 0,
      stages: [
        { duration: '30s', target: 50 },
        { duration: '1m', target: 100 },
        { duration: '1m', target: 200 },
        { duration: '30s', target: 0 },
      ],
      startTime: '30s',
      tags: { scenario: 'throughput' },
    },
    // Latency test - steady load to measure response times
    latency: {
      executor: 'constant-arrival-rate',
      rate: 100,
      timeUnit: '1s',
      duration: '2m',
      preAllocatedVUs: 50,
      maxVUs: 200,
      startTime: '4m',
      tags: { scenario: 'latency' },
    },
    // Spike test - sudden burst of traffic
    spike: {
      executor: 'ramping-vus',
      startVUs: 10,
      stages: [
        { duration: '10s', target: 10 },
        { duration: '5s', target: 500 },
        { duration: '30s', target: 500 },
        { duration: '10s', target: 10 },
      ],
      startTime: '6m30s',
      tags: { scenario: 'spike' },
    },
  },
  // Realistic thresholds accounting for weather service delays (100-500ms)
  thresholds: {
    http_req_duration: ['p(95)<3000', 'p(99)<5000'],
    errors: ['rate<0.05'],
    reactive_latency: ['p(95)<3500'],
    vthreads_latency: ['p(95)<2000'],
  },
};

// Sensor IDs for random selection
const sensors = ['t-1', 't-2', 't-3', 't-4', 't-5', 't-6'];

function randomSensor() {
  return sensors[Math.floor(Math.random() * sensors.length)];
}

function randomTemp() {
  return (18 + Math.random() * 12).toFixed(1);
}

// POST a reading to an endpoint
function postReading(baseUrl, name, latencyMetric) {
  const payload = JSON.stringify({
    sensorId: randomSensor(),
    temperature: parseFloat(randomTemp()),
    timestamp: new Date().toISOString(),
  });

  const params = {
    headers: { 'Content-Type': 'application/json' },
    tags: { name: `${name}_post_reading` },
  };

  const start = Date.now();
  const res = http.post(`${baseUrl}/api/readings`, payload, params);
  const duration = Date.now() - start;

  latencyMetric.add(duration);

  const success = check(res, {
    [`${name} status is 200`]: (r) => r.status === 200,
    [`${name} has body`]: (r) => r.body && r.body.length > 0,
  });

  errorRate.add(!success);
  return res;
}

// GET status endpoint
function getStatus(baseUrl, name) {
  const params = { tags: { name: `${name}_get_status` } };
  const res = http.get(`${baseUrl}/api/status`, params);

  check(res, {
    [`${name} status is 200`]: (r) => r.status === 200,
  });

  return res;
}

// GET history endpoint
function getHistory(baseUrl, name) {
  const sensorId = randomSensor();
  const params = { tags: { name: `${name}_get_history` } };
  const res = http.get(`${baseUrl}/api/readings/history?sensorId=${sensorId}`, params);

  check(res, {
    [`${name} status is 200`]: (r) => r.status === 200,
  });

  return res;
}

// Main test function
export default function () {
  // Test both endpoints with similar load
  const scenario = __ENV.SCENARIO || 'both';

  if (scenario === 'reactive' || scenario === 'both') {
    // POST reading to reactive
    postReading(REACTIVE_URL, 'reactive', reactiveLatency);

    // Occasionally get status and history
    if (Math.random() < 0.1) {
      getStatus(REACTIVE_URL, 'reactive');
    }
    if (Math.random() < 0.05) {
      getHistory(REACTIVE_URL, 'reactive');
    }
  }

  if (scenario === 'vthreads' || scenario === 'both') {
    // POST reading to vthreads
    postReading(VTHREADS_URL, 'vthreads', vthreadsLatency);

    // Occasionally get status and history
    if (Math.random() < 0.1) {
      getStatus(VTHREADS_URL, 'vthreads');
    }
    if (Math.random() < 0.05) {
      getHistory(VTHREADS_URL, 'vthreads');
    }
  }

  sleep(0.1); // Small pause between iterations
}

// Summary handler for custom output
export function handleSummary(data) {
  const summary = {
    timestamp: new Date().toISOString(),
    scenarios: data.metrics,
    reactive: {
      latency_p50: data.metrics.reactive_latency?.values?.['p(50)'] || 0,
      latency_p95: data.metrics.reactive_latency?.values?.['p(95)'] || 0,
      latency_p99: data.metrics.reactive_latency?.values?.['p(99)'] || 0,
      latency_avg: data.metrics.reactive_latency?.values?.avg || 0,
    },
    vthreads: {
      latency_p50: data.metrics.vthreads_latency?.values?.['p(50)'] || 0,
      latency_p95: data.metrics.vthreads_latency?.values?.['p(95)'] || 0,
      latency_p99: data.metrics.vthreads_latency?.values?.['p(99)'] || 0,
      latency_avg: data.metrics.vthreads_latency?.values?.avg || 0,
    },
    overall: {
      total_requests: data.metrics.http_reqs?.values?.count || 0,
      error_rate: data.metrics.errors?.values?.rate || 0,
      req_duration_p95: data.metrics.http_req_duration?.values?.['p(95)'] || 0,
    },
  };

  console.log('\n' + '='.repeat(70));
  console.log('                    BENCHMARK RESULTS SUMMARY');
  console.log('='.repeat(70));
  console.log(`\nTotal Requests: ${summary.overall.total_requests}`);
  console.log(`Error Rate: ${(summary.overall.error_rate * 100).toFixed(2)}%`);
  console.log(`\n${'─'.repeat(70)}`);
  console.log('                         LATENCY COMPARISON');
  console.log('─'.repeat(70));
  console.log(`\n${'Metric'.padEnd(20)} ${'Reactive'.padEnd(15)} ${'VThreads'.padEnd(15)} Winner`);
  console.log('─'.repeat(70));

  const metrics = ['p50', 'p95', 'p99', 'avg'];
  metrics.forEach(m => {
    const r = summary.reactive[`latency_${m}`] || 0;
    const v = summary.vthreads[`latency_${m}`] || 0;
    const winner = r < v ? 'Reactive' : (v < r ? 'VThreads' : 'Tie');
    console.log(`${m.toUpperCase().padEnd(20)} ${r.toFixed(2).padEnd(15)}ms ${v.toFixed(2).padEnd(15)}ms ${winner}`);
  });

  console.log('\n' + '='.repeat(70) + '\n');

  return {
    'benchmark/results.json': JSON.stringify(summary, null, 2),
    stdout: '', // Suppress default output
  };
}
