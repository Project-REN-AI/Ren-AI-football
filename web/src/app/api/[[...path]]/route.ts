// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { problemResponse, problemRoute, type RouteHandler } from "../../../http/problem-response";

const notFound: RouteHandler<unknown> = async (request) =>
  problemResponse(request, { code: "common.not-found", detail: "No API route matches the request path." });

export const { GET, HEAD, POST, PUT, PATCH, DELETE, OPTIONS } = problemRoute("/api/[[...path]]", {
  GET: notFound,
  HEAD: notFound,
  POST: notFound,
  PUT: notFound,
  PATCH: notFound,
  DELETE: notFound,
  OPTIONS: notFound,
});
