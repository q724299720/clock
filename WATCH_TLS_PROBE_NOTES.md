# Wearable Watch HTTP/TLS Probe Notes

Purpose:

- expose a plain HTTP endpoint for wearable probe traffic
- compare wearable behavior across:
  - public HTTPS
  - app HTTPS
  - app HTTP

## Required endpoint

The watch probe expects:

- `https://your-domain.example.com/actuator/health`
- `http://your-domain.example.com/watch-health`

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

This pattern means the wearable can reach the domain, but fails on the app site's TLS or certificate chain.
