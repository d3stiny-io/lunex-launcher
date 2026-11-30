import { authorization } from "./sigv4.js";

// Only these files are served. Everything else in the bucket stays private.
const ALLOWED = new Set(["java17.tar.xz", "java21.tar.xz", "SHA256SUMS.txt", "NOTICE.txt"]);
const PREFIX = "/download/runtime/";

export default {
  async fetch(request, env) {
    if (request.method !== "GET" && request.method !== "HEAD") {
      return new Response("Method not allowed", { status: 405 });
    }

    const path = new URL(request.url).pathname;
    if (!path.startsWith(PREFIX)) {
      return new Response("Not found", { status: 404 });
    }
    const name = path.slice(PREFIX.length);
    if (!ALLOWED.has(name)) {
      return new Response("Not found", { status: 404 });
    }

    const key = `/${env.TIGRIS_BUCKET}/${name}`;
    const url = `${env.TIGRIS_ENDPOINT}${key}`;
    const host = new URL(env.TIGRIS_ENDPOINT).host;
    const amzDate = new Date().toISOString().replace(/[:-]|\.\d{3}/g, "");
    const payloadHash = "UNSIGNED-PAYLOAD";

    const auth = await authorization({
      method: "GET",
      url,
      headers: { host, "x-amz-content-sha256": payloadHash, "x-amz-date": amzDate },
      payloadHash,
      accessKeyId: env.TIGRIS_ACCESS_KEY_ID,
      secretAccessKey: env.TIGRIS_SECRET_ACCESS_KEY,
      region: "auto",
      service: "s3",
    });

    const upstream = await fetch(url, {
      method: "GET",
      headers: { "x-amz-date": amzDate, "x-amz-content-sha256": payloadHash, Authorization: auth },
    });
    if (upstream.status === 404) {
      return new Response("Not found", { status: 404 });
    }
    if (!upstream.ok) {
      return new Response("Storage unavailable", { status: 502 });
    }

    const headers = new Headers({
      "Content-Type": "application/octet-stream",
      "Cache-Control": "public, max-age=300",
    });
    const length = upstream.headers.get("content-length");
    if (length) headers.set("Content-Length", length);

    return new Response(request.method === "HEAD" ? null : upstream.body, { status: 200, headers });
  },
};
