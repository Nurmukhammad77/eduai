// Outgoing email (password reset). Uses Gmail SMTP by default:
//   SMTP_USER = your Gmail address, SMTP_PASS = a Gmail "App password" (16 characters).
// Optional: SMTP_HOST / SMTP_PORT for another provider, SMTP_FROM for the sender address.
// MAIL_TRANSPORT=json is for local tests only: messages are collected in `outbox`.
import nodemailer from "nodemailer";

const testMode = process.env.MAIL_TRANSPORT === "json";
export const mailEnabled = testMode || Boolean(process.env.SMTP_USER && process.env.SMTP_PASS);
export const outbox = [];

let transport = null;
function getTransport() {
  if (transport) return transport;
  transport = testMode
    ? nodemailer.createTransport({ jsonTransport: true })
    : nodemailer.createTransport({
        host: process.env.SMTP_HOST || "smtp.gmail.com",
        port: Number(process.env.SMTP_PORT || 465),
        secure: Number(process.env.SMTP_PORT || 465) === 465,
        auth: { user: process.env.SMTP_USER, pass: process.env.SMTP_PASS },
      });
  return transport;
}

export async function sendMail({ to, subject, text, html }) {
  const from = `"EDUAI" <${process.env.SMTP_FROM || process.env.SMTP_USER || "test@example.com"}>`;
  await getTransport().sendMail({ from, to, subject, text, html });
  if (testMode) outbox.push({ to, subject, text });
}

const esc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);

export function resetPasswordEmail(name, url) {
  const greeting = name ? `Salom, ${name}!` : "Salom!";
  return {
    subject: "EDUAI — parolni tiklash",
    text:
      `${greeting}\n\nEDUAI hisobingiz parolini tiklash uchun quyidagi havolani oching (1 soat amal qiladi):\n${url}\n\n` +
      "Agar buni siz so‘ramagan bo‘lsangiz, bu xatni e’tiborsiz qoldiring — parolingiz o‘zgarmaydi.\n\nEDUAI",
    html: `<div style="font-family:Arial,sans-serif;max-width:480px;margin:0 auto;padding:24px;color:#25262B">
  <p style="font-size:20px;font-weight:700;margin:0 0 16px">EDU<span style="color:#2E4268">AI</span></p>
  <p>${esc(greeting)}</p>
  <p>EDUAI hisobingiz parolini tiklash uchun tugmani bosing. Havola <strong>1 soat</strong> amal qiladi.</p>
  <p style="margin:28px 0"><a href="${esc(url)}" style="background:#2E4268;color:#fff;padding:14px 24px;border-radius:999px;text-decoration:none;font-weight:600">Yangi parol o‘rnatish</a></p>
  <p style="color:#5B5D66;font-size:14px">Agar buni siz so‘ramagan bo‘lsangiz, bu xatni e’tiborsiz qoldiring — parolingiz o‘zgarmaydi.</p>
</div>`,
  };
}
