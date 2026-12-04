import http from 'k6/http';
import { check, fail } from 'k6';

const BASE_URL = (__ENV.BASE_URL || 'http://host.docker.internal:8080').replace(/\/+$/, '');
const DESTINATION = __ENV.DESTINATION_URL || 'https://example.com/k6-warm-cache';

export const options = {
  vus: Number(__ENV.VUS || 20),
  duration: __ENV.DURATION || '20s',
  summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
};

export function setup() {
  let token = __ENV.ACCESS_TOKEN || '';
  if (!token) {
    const email = __ENV.EMAIL;
    const password = __ENV.PASSWORD;
    if (!email || !password) {
      fail('Provide ACCESS_TOKEN or EMAIL and PASSWORD environment variables.');
    }
    const loginRes = http.post(
      `${BASE_URL}/api/v1/auth/login`,
      JSON.stringify({ email, password }),
      { headers: { 'Content-Type': 'application/json' } }
    );
    if (loginRes.status !== 200) {
      fail(`Login failed with status ${loginRes.status}`);
    }
    token = loginRes.json('accessToken');
  }

  const createRes = http.post(
    `${BASE_URL}/api/v1/links`,
    JSON.stringify({ destinationUrl: DESTINATION, title: 'k6 redirect benchmark' }),
    {
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${token}`,
      },
    }
  );
  if (createRes.status !== 201) {
    fail(`Link creation failed with status ${createRes.status}`);
  }
  const code = createRes.json('code');
  const id = createRes.json('id');

  const warmRes = http.get(`${BASE_URL}/${code}`, { redirects: 0 });
  if (warmRes.status !== 302) {
    fail(`Warm-up redirect failed with status ${warmRes.status}`);
  }

  return { code, id, token };
}

export default function (data) {
  const res = http.get(`${BASE_URL}/${data.code}`, { redirects: 0 });
  check(res, {
    'status is 302': (r) => r.status === 302,
    'location matches': (r) => r.headers.Location === DESTINATION,
  });
}

export function teardown(data) {
  if (!data || !data.id || !data.token) return;
  http.del(`${BASE_URL}/api/v1/links/${data.id}`, null, {
    headers: { Authorization: `Bearer ${data.token}` },
  });
}
