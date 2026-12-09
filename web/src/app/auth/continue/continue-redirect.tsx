"use client";

import { useRouter } from "next/navigation";
import { useEffect } from "react";
import { afterSignIn } from "../../../auth/redirect";
import { clearSavedData } from "../../../pwa/saved";

/**
 * Google's sign-in ends here. The page the visitor was heading for was remembered before they
 * left, so this sends them there, or home when there was none.
 */
export function ContinueRedirect() {
  const router = useRouter();
  useEffect(() => {
    // A new session starts clean: what an earlier one saved on this device is not shown to it.
    void clearSavedData();
    router.replace(afterSignIn());
  }, [router]);
  return <p>Signing you in.</p>;
}
