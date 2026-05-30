export interface Env {
  AUDIXA_BUCKET: R2Bucket;
}

const jsonHeaders = {
  "content-type": "application/json; charset=utf-8"
};

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);

    if (request.method === "GET" && url.pathname === "/health") {
      return Response.json({ ok: true }, { headers: jsonHeaders });
    }

    if (request.method === "GET" && url.pathname === "/v1/library/manifest") {
      const object = await env.AUDIXA_BUCKET.get("catalog/sync-manifest.json");
      if (!object) {
        return Response.json(
          {
            schemaVersion: 1,
            libraryId: "library_personal",
            generatedAt: new Date(0).toISOString(),
            works: []
          },
          { headers: jsonHeaders }
        );
      }

      return new Response(object.body, {
        headers: {
          ...jsonHeaders,
          etag: object.httpEtag
        }
      });
    }

    return Response.json({ error: "not_found" }, { status: 404, headers: jsonHeaders });
  }
};
