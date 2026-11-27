# GT5 HTTP/TLS Probe Notes

Purpose:

- expose a plain HTTP endpoint for GT5 probe traffic
- compare GT5 behavior across:
  - public HTTPS
  - app HTTPS
  - app HTTP

## Required endpoint

The watch probe expects:

- `https://clock.qiuxinmin.cn/actuator/health`
- `http://clock.qiuxinmin.cn/watch-health`

The plain HTTP endpoint must **not** redirect to HTTPS.

## Backend change

Backend now accepts both:

- `/actuator/health`
- `/watch-health`

and returns a small JSON payload including `status`, `path`, and detected `scheme`.

## Nginx requirement

If the live site currently forces HTTP -> HTTPS globally, add an exception for:

- `location = /watch-health`

That location should be served directly and must not return a 301/302 to HTTPS.

## Expected interpretation

- public HTTPS OK
- app HTTPS fail
- app HTTP OK

This pattern means GT5 can reach the domain, but fails on the app site's TLS or certificate chain.
