import { useEffect, useRef, useState } from "react";

/**
 * Asks the AI for a name once something's details are filled in, and again whenever they change —
 * but only while the name is blank or was itself generated. A name somebody typed is never touched.
 *
 * `signature` is a string describing the details the name should reflect, or null while they are
 * incomplete. The signature at mount counts as already named, so opening a saved flow does not
 * send a request per node; a blank name is filled regardless.
 *
 * `apply` must merge the name into the *current* state (by id, through a functional update), since
 * the answer arrives a second or two after the request and the user may have kept editing.
 *
 * @returns true while a request is in flight, for a "naming…" hint
 */
export function useAutoName({ enabled, eligible, blank, signature, fetchName, apply, delay = 1200 }) {
  const namedFor = useRef(signature);
  const [pending, setPending] = useState(false);

  // Latest callbacks without re-arming the timer every render.
  const fetchRef = useRef(fetchName);
  const applyRef = useRef(apply);
  fetchRef.current = fetchName;
  applyRef.current = apply;

  useEffect(() => {
    if (!enabled || !eligible || !signature) return undefined;
    if (!blank && namedFor.current === signature) return undefined;

    let cancelled = false;
    const timer = setTimeout(async () => {
      setPending(true);
      try {
        const result = await fetchRef.current();
        if (!cancelled && result?.name) {
          namedFor.current = signature;
          applyRef.current(result.name);
        }
      } catch {
        // Gateway down or AI naming off: keep whatever name there is. Saving still works — the
        // backend fills a blank name itself.
      } finally {
        if (!cancelled) setPending(false);
      }
    }, delay);

    return () => {
      cancelled = true;
      clearTimeout(timer);
      setPending(false);
    };
  }, [enabled, eligible, blank, signature, delay]);

  return pending;
}
