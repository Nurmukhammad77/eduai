// Original files uploaded to Smart PDF, kept in Netlify Blobs.
// The region is passed on every call: site-wide stores otherwise default to us-east-2.
import { getStore } from "@netlify/blobs";

export const files = () => getStore({ name: "documents", region: "eu-central-1", consistency: "strong" });
