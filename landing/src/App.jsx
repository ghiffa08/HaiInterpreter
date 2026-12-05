import { useState } from "react";
import { AnimatePresence, motion } from "motion/react";
import { Download } from "lucide-react";
import BlurText from "./components/BlurText";
import KineticBackdrop from "./components/KineticBackdrop";
import Magnet from "./components/Magnet";
import TiltedPhoneMockup from "./components/TiltedPhoneMockup";

const SETUP_STEPS = [
  {
    id: "01",
    title: "Install & Pilih Bahasa",
    short: "Pasang APK",
    desc: "Pasang aplikasinya di HP Android, izinkan mikrofon, lalu pilih bahasa yang mau dipakai — misalnya Tionghoa (Taiwan) ⇄ Indonesia.",
    previewLabel: "Pengaturan Awal",
    previewMain: "Tionghoa (Taiwan) ⇄ Indonesia",
    previewSub: "Cuma butuh 1 menit, langsung siap dipakai.",
  },
  {
    id: "02",
    title: "Unduh Paket Offline di Settings",
    short: "Paket Offline",
    desc: "Download paket bahasa langsung dari menu Settings supaya Live Interpreter bisa jalan mulus tanpa internet dan nggak boros kuota.",
    previewLabel: "Menu Settings → Paket Bahasa",
    previewMain: "Bahasa Indonesia & Mandarin Terpasang",
    previewSub: "Aman dipakai di pesawat, basement, atau gedung padat.",
  },
  {
    id: "03",
    title: "Tambah Kunci AI (Opsional)",
    short: "Kunci AI",
    desc: "Kalau mau hasil obrolan makin luwes pas lagi online, tinggal tempel kunci AI kamu di Settings. Nggak diisi juga tetap aman dipakai offline.",
    previewLabel: "Mode Pintar (Opsional)",
    previewMain: "Terjemahan Kontekstual Aktif",
    previewSub: "Otomatis pindah ke mode offline kalau sinyal hilang.",
  },
];

const revealUp = {
  initial: { opacity: 0, y: 28 },
  whileInView: { opacity: 1, y: 0 },
  viewport: { once: true, amount: 0.2 },
  transition: { duration: 0.55, ease: [0.22, 1, 0.36, 1] },
};

export default function App() {
  const [activeStep, setActiveStep] = useState(0);
  const [translateTab, setTranslateTab] = useState("mic");

  const currentStep = SETUP_STEPS[activeStep];

  return (
    <div className="relative min-h-screen overflow-x-clip bg-[#F7F3EE] text-[#1C1917]">
      <KineticBackdrop />

      <a
        href="#main"
        className="sr-only focus:not-sr-only focus:fixed focus:left-4 focus:top-4 focus:z-50 focus:rounded-xl focus:bg-[#1C1917] focus:px-4 focus:py-2 focus:text-sm focus:font-bold focus:text-white"
      >
        Langsung ke konten
      </a>

      {/* Minimal Sticky Header */}
      <header className="sticky top-0 z-40 border-b border-[#E8E0D6] bg-[#F7F3EE]/85 backdrop-blur-md">
        <div className="mx-auto flex max-w-6xl items-center justify-between gap-3 px-4 py-3 sm:px-5 sm:py-3.5">
          <a href="#top" className="flex min-w-0 items-center gap-2 font-extrabold tracking-tight sm:gap-2.5">
            <span
              aria-hidden="true"
              className="grid h-8 w-8 shrink-0 place-items-center rounded-xl bg-[#FF5A1F] text-[11px] font-extrabold text-white shadow-sm sm:h-9 sm:w-9 sm:text-xs"
            >
              口译
            </span>
            <span className="truncate text-sm sm:text-base">HaiInterpreter</span>
            <span className="hidden text-sm font-semibold text-[#78716C] sm:inline">
              · Hai 口译
            </span>
            <span className="hidden rounded-full border border-[#FFE2CE] bg-[#FFF0E6] px-2 py-0.5 text-[10px] font-extrabold uppercase tracking-wider text-[#E04812] sm:inline-flex">
              Beta
            </span>
          </a>

          <nav aria-label="Navigasi utama" className="flex shrink-0 items-center gap-6">
            <a
              href="#fitur"
              className="hidden text-sm font-semibold text-[#57534E] transition-colors hover:text-[#FF5A1F] md:inline"
            >
              Fitur
            </a>
            <a
              href="#online-offline"
              className="hidden text-sm font-semibold text-[#57534E] transition-colors hover:text-[#FF5A1F] md:inline"
            >
              Online &amp; Offline
            </a>
            <a
              href="#setup"
              className="hidden text-sm font-semibold text-[#57534E] transition-colors hover:text-[#FF5A1F] md:inline"
            >
              Cara Pakai
            </a>
            <a
              href="https://github.com/ghiffa08/HaiInterpreter/releases/latest/download/HaiInterpreter.apk"
              target="_blank"
              rel="noreferrer"
              className="inline-flex shrink-0 items-center gap-1.5 whitespace-nowrap rounded-full bg-[#FF5A1F] px-3.5 py-2 text-xs font-bold text-white shadow-[0_8px_20px_-6px_rgba(255,90,31,0.45)] transition-colors hover:bg-[#E04812] sm:gap-2 sm:px-4 sm:text-sm"
            >
              <Download className="h-3.5 w-3.5 sm:h-4 sm:w-4" aria-hidden="true" />
              <span>Download APK</span>
            </a>
          </nav>
        </div>
      </header>

      <main id="main" className="relative z-10">
        {/* Hero Section */}
        <section id="top" className="mx-auto max-w-6xl px-5 pb-16 pt-10 sm:pb-24 sm:pt-16">
          <div className="grid items-center gap-12 lg:grid-cols-[1.1fr_0.9fr]">
            <div>
              <motion.p
                initial={{ opacity: 0, y: 8 }}
                animate={{ opacity: 1, y: 0 }}
                transition={{ duration: 0.4 }}
                className="mb-5 inline-flex items-center gap-2 rounded-full border border-[#FFE2CE] bg-[#FFF0E6] px-3.5 py-1.5 text-xs font-bold text-[#E04812]"
              >
                <span className="h-2 w-2 rounded-full bg-[#FF5A1F]" aria-hidden="true" />
                Under Development · Masih terus disempurnakan
              </motion.p>

              <BlurText
                text="Ngobrol lintas bahasa,"
                accentText="nggak pakai ribet."
                className="mb-5 text-4xl font-extrabold leading-[1.06] tracking-tight sm:text-5xl lg:text-[3.45rem]"
              />

              <motion.p
                initial={{ opacity: 0, y: 10 }}
                animate={{ opacity: 1, y: 0 }}
                transition={{ duration: 0.45, delay: 0.25 }}
                className="mb-8 max-w-xl text-base leading-relaxed text-[#57534E] sm:text-lg"
              >
                Dari ketik cepat, Walkie-Talkie 2 arah, sampai dengerin pembicara langsung lewat TWS. Tetap lancar dipakai seharian, mau lagi ada sinyal ataupun lagi offline.
              </motion.p>

              <motion.div
                initial={{ opacity: 0, y: 10 }}
                animate={{ opacity: 1, y: 0 }}
                transition={{ duration: 0.45, delay: 0.35 }}
                className="mb-7 flex flex-wrap items-center gap-3.5"
              >
                <Magnet>
                  <a
                    href="https://github.com/ghiffa08/HaiInterpreter/releases/latest/download/HaiInterpreter.apk"
                    target="_blank"
                    rel="noreferrer"
                    className="inline-flex items-center gap-2.5 rounded-full bg-[#FF5A1F] px-6 py-3.5 text-sm font-bold text-white shadow-[0_12px_26px_-8px_rgba(255,90,31,0.48)] transition-colors hover:bg-[#E04812]"
                  >
                    <Download className="h-4 w-4" aria-hidden="true" />
                    Download APK Android
                  </a>
                </Magnet>

                <a
                  href="#fitur"
                  className="inline-flex items-center rounded-full border border-[#E8E0D6] bg-white px-5 py-3.5 text-sm font-bold text-[#1C1917] transition-colors hover:border-[#D6CBC0] hover:bg-[#FFF0E6]"
                >
                  Lihat Fiturnya
                </a>
              </motion.div>

              <p className="text-sm font-semibold text-[#78716C]">
                Tionghoa (Taiwan), Tiongkok &amp; Indonesia · Hemat kuota seharian · Bisa full offline
              </p>
            </div>

            <aside aria-label="Mockup HP aplikasi HaiInterpreter">
              <TiltedPhoneMockup />
            </aside>
          </div>
        </section>

        {/* Duolingo-style Alternating Zig-Zag Feature Sections with On-Scroll Animation */}
        <section id="fitur" className="mx-auto max-w-6xl space-y-20 px-5 py-16 sm:space-y-28">
          {/* Row 1: Text Left, Interactive Visual Right */}
          <motion.div
            {...revealUp}
            className="grid items-center gap-10 lg:grid-cols-2 lg:gap-16"
          >
            <div>
              <p className="mb-3 text-xs font-extrabold uppercase tracking-wider text-[#FF5A1F]">
                01 · Translate &amp; Mic Cepat
              </p>
              <h2 className="mb-4 text-3xl font-extrabold leading-tight tracking-tight sm:text-4xl">
                Ketik atau ngomong, langsung jadi dalam sekali tap.
              </h2>
              <p className="text-base leading-relaxed text-[#57534E] sm:text-lg">
                Pas banget buat nanya arah, pesan makanan, atau chat cepat. Pencet mic, ngomong santai, hasilnya langsung diterjemahin dan dibacain otomatis.
              </p>
            </div>

            <div className="rounded-[2rem] border border-[#E8E0D6] bg-white p-6 shadow-[0_18px_40px_-20px_rgba(28,25,23,0.12)] sm:p-8">
              <div className="mb-5 inline-flex rounded-full bg-[#F7F3EE] p-1">
                <button
                  type="button"
                  onClick={() => setTranslateTab("mic")}
                  className={`rounded-full px-4 py-1.5 text-xs font-bold transition-colors ${
                    translateTab === "mic"
                      ? "bg-[#FF5A1F] text-white"
                      : "text-[#57534E] hover:text-[#1C1917]"
                  }`}
                >
                  Pakai Suara
                </button>
                <button
                  type="button"
                  onClick={() => setTranslateTab("text")}
                  className={`rounded-full px-4 py-1.5 text-xs font-bold transition-colors ${
                    translateTab === "text"
                      ? "bg-[#FF5A1F] text-white"
                      : "text-[#57534E] hover:text-[#1C1917]"
                  }`}
                >
                  Ketik Cepat
                </button>
              </div>

              <AnimatePresence mode="wait">
                <motion.div
                  key={translateTab}
                  initial={{ opacity: 0, y: 8 }}
                  animate={{ opacity: 1, y: 0 }}
                  exit={{ opacity: 0, y: -8 }}
                  transition={{ duration: 0.22 }}
                  className="space-y-3"
                >
                  <div className="rounded-2xl border border-[#E8E0D6] bg-[#F7F3EE] p-4">
                    <p className="mb-1 text-[11px] font-bold uppercase tracking-wider text-[#78716C]">
                      Indonesia
                    </p>
                    <p className="text-base font-bold text-[#1C1917]">
                      {translateTab === "mic"
                        ? "Permisi, stasiun MRT terdekat sebelah mana ya?"
                        : "Boleh minta menu yang nggak pedas?"}
                    </p>
                  </div>

                  <div className="rounded-2xl border border-[#FFE2CE] bg-[#FFF0E6] p-4">
                    <p className="mb-1 text-[11px] font-bold uppercase tracking-wider text-[#E04812]">
                      Tionghoa (Taiwan)
                    </p>
                    <p className="text-base font-bold text-[#1C1917]">
                      {translateTab === "mic"
                        ? "不好意思，請問最近的捷運站在哪裡？"
                        : "請問可以給我一份不辣的菜單嗎？"}
                    </p>
                  </div>
                </motion.div>
              </AnimatePresence>
            </div>
          </motion.div>

          {/* Row 2: Visual Left, Text Right */}
          <motion.div
            {...revealUp}
            className="grid items-center gap-10 lg:grid-cols-2 lg:gap-16"
          >
            <div className="order-2 rounded-[2rem] border border-[#E8E0D6] bg-white p-6 shadow-[0_18px_40px_-20px_rgba(28,25,23,0.12)] sm:p-8 lg:order-1">
              <div className="space-y-3.5">
                <motion.div
                  initial={{ opacity: 0, x: 16 }}
                  whileInView={{ opacity: 1, x: 0 }}
                  viewport={{ once: true, amount: 0.4 }}
                  transition={{ duration: 0.4, delay: 0.05 }}
                  className="ml-auto max-w-[85%] rounded-2xl rounded-br-sm bg-[#FF5A1F] px-4 py-3 text-white"
                >
                  <p className="text-sm font-semibold">
                    Besok acara mulainya jam sembilan pagi ya?
                  </p>
                  <p className="mt-1 text-[11px] font-semibold text-white/80">
                    Kamu · Indonesia
                  </p>
                </motion.div>

                <motion.div
                  initial={{ opacity: 0, x: -16 }}
                  whileInView={{ opacity: 1, x: 0 }}
                  viewport={{ once: true, amount: 0.4 }}
                  transition={{ duration: 0.4, delay: 0.16 }}
                  className="mr-auto max-w-[85%] rounded-2xl rounded-bl-sm border border-[#E8E0D6] bg-[#F7F3EE] px-4 py-3 text-[#1C1917]"
                >
                  <p className="text-sm font-bold">
                    對，明天早上九點準時開始！
                  </p>
                  <p className="mt-1 text-[11px] font-semibold text-[#78716C]">
                    Teman Taiwan · Tionghoa (TW)
                  </p>
                </motion.div>

                <motion.div
                  initial={{ opacity: 0, x: 16 }}
                  whileInView={{ opacity: 1, x: 0 }}
                  viewport={{ once: true, amount: 0.4 }}
                  transition={{ duration: 0.4, delay: 0.28 }}
                  className="ml-auto max-w-[85%] rounded-2xl rounded-br-sm bg-[#FF5A1F] px-4 py-3 text-white"
                >
                  <p className="text-sm font-semibold">
                    Siap, nanti kita ketemu di lobi depan.
                  </p>
                  <p className="mt-1 text-[11px] font-semibold text-white/80">
                    Oke, langsung dibacain suaranya
                  </p>
                </motion.div>
              </div>
            </div>

            <div className="order-1 lg:order-2">
              <p className="mb-3 text-xs font-extrabold uppercase tracking-wider text-[#FF5A1F]">
                02 · Walkie-Talkie 2 Arah
              </p>
              <h2 className="mb-4 text-3xl font-extrabold leading-tight tracking-tight sm:text-4xl">
                Ngobrol dua arah terasa ngalir, nggak kaku.
              </h2>
              <p className="text-base leading-relaxed text-[#57534E] sm:text-lg">
                Tinggal gantian pencet atau nyalakan mode otomatis. Bahasa terjemahannya disesuaikan dengan gaya obrolan sehari-hari, jadi lawan bicara langsung nangkep maksud kamu.
              </p>
            </div>
          </motion.div>

          {/* Row 3: Text Left, Visual Right */}
          <motion.div
            {...revealUp}
            className="grid items-center gap-10 lg:grid-cols-2 lg:gap-16"
          >
            <div>
              <p className="mb-3 text-xs font-extrabold uppercase tracking-wider text-[#FF5A1F]">
                03 · Live Interpreter (Pakai TWS)
              </p>
              <h2 className="mb-4 text-3xl font-extrabold leading-tight tracking-tight sm:text-4xl">
                Dengerin seminar langsung di telinga, real-time.
              </h2>
              <p className="text-base leading-relaxed text-[#57534E] sm:text-lg">
                Colok earphone TWS saat seminar atau meeting. Mode ini jalan langsung di HP tanpa nunggu sinyal, jadi suara pembicara terus ngalir tanpa ketinggalan topik.
              </p>
            </div>

            <div className="rounded-[2rem] border border-[#FFE2CE] bg-[#FFF0E6] p-6 sm:p-8">
              <div className="mb-4 flex items-center justify-between">
                <span className="inline-flex items-center gap-2 rounded-full bg-white px-3 py-1 text-xs font-extrabold text-[#E04812]">
                  <span className="h-2 w-2 rounded-full bg-[#FF5A1F]" aria-hidden="true" />
                  Live di Earphone TWS
                </span>
                <span className="text-xs font-bold text-[#78716C]">Mode Offline Aktif</span>
              </div>

              <div className="space-y-3 rounded-2xl bg-white p-5 shadow-sm">
                <p className="text-xs font-bold uppercase tracking-wider text-[#78716C]">
                  Pembicara di panggung
                </p>
                <p className="text-sm font-semibold text-[#57534E]">
                  「接下來我們看看怎麼讓應用在沒有網路時也能順暢運作。」
                </p>
                <hr className="border-[#E8E0D6]" />
                <p className="text-xs font-bold uppercase tracking-wider text-[#FF5A1F]">
                  Masuk ke telinga kamu
                </p>
                <p className="text-base font-extrabold text-[#1C1917]">
                  “Berikutnya kita lihat gimana bikin aplikasi tetap jalan lancar meski tanpa internet.”
                </p>
              </div>
            </div>
          </motion.div>
        </section>

        {/* Full-Width Contrast Band: Online vs Offline */}
        <section id="online-offline" className="relative z-10 bg-[#1C1917] py-20 text-white">
          <motion.div {...revealUp} className="mx-auto max-w-6xl px-5">
            <div className="mb-12 max-w-2xl">
              <p className="mb-2 text-xs font-extrabold uppercase tracking-wider text-[#FF5A1F]">
                Dua Kekuatan Dalam Satu Aplikasi
              </p>
              <h2 className="mb-3 text-3xl font-extrabold tracking-tight sm:text-4xl">
                Lagi ada sinyal ngebut, sinyal hilang tetap aman.
              </h2>
              <p className="text-base text-[#D6D3D1]">
                Nggak perlu panik pas Wi-Fi gedung lagi penuh atau lagi di perjalanan.
              </p>
            </div>

            <div className="grid gap-6 md:grid-cols-2">
              <motion.div
                initial={{ opacity: 0, y: 20 }}
                whileInView={{ opacity: 1, y: 0 }}
                viewport={{ once: true, amount: 0.3 }}
                transition={{ duration: 0.45 }}
                className="rounded-3xl border border-white/10 bg-white/5 p-8"
              >
                <p className="mb-3 text-xs font-extrabold uppercase tracking-wider text-[#FF5A1F]">
                  Saat Online
                </p>
                <h3 className="mb-3 text-xl font-extrabold">
                  Ngerti konteks obrolan sehari-hari
                </h3>
                <p className="text-sm leading-relaxed text-[#D6D3D1]">
                  Saat terhubung internet, Translate dan Walkie-Talkie memakai AI pintar supaya hasil terjemahan lebih natural dan luwes. Kalau tiba-tiba putus, otomatis pindah ke mode offline.
                </p>
              </motion.div>

              <motion.div
                initial={{ opacity: 0, y: 20 }}
                whileInView={{ opacity: 1, y: 0 }}
                viewport={{ once: true, amount: 0.3 }}
                transition={{ duration: 0.45, delay: 0.12 }}
                className="rounded-3xl border border-white/10 bg-white/5 p-8"
              >
                <p className="mb-3 text-xs font-extrabold uppercase tracking-wider text-[#FFE2CE]">
                  Saat Offline
                </p>
                <h3 className="mb-3 text-xl font-extrabold">
                  Langsung jalan di HP, 0 kuota
                </h3>
                <p className="text-sm leading-relaxed text-[#D6D3D1]">
                  Live Interpreter bekerja penuh langsung di HP kamu. Suara pembicara langsung diproses tanpa antre jaringan, jadi hemat kuota dan tetap responsif seharian.
                </p>
              </motion.div>
            </div>
          </motion.div>
        </section>

        {/* Interactive Stepper: Cara Pakai & Setup */}
        <section id="setup" className="mx-auto max-w-6xl px-5 py-20">
          <motion.div {...revealUp}>
            <div className="mb-10 max-w-xl">
              <p className="mb-2 text-xs font-extrabold uppercase tracking-wider text-[#E04812]">
                Cara Pakai &amp; Setup
              </p>
              <h2 className="mb-3 text-3xl font-extrabold tracking-tight sm:text-4xl">
                Cuma 3 langkah santai buat mulai
              </h2>
              <p className="text-base text-[#57534E]">
                Klik tiap langkah buat lihat ringkasannya. Sekali atur, langsung siap dipakai kapan saja.
              </p>
            </div>

            <div className="grid items-start gap-8 lg:grid-cols-[1fr_1fr]">
              <div className="space-y-3">
                {SETUP_STEPS.map((step, index) => {
                  const isActive = index === activeStep;
                  return (
                    <button
                      key={step.id}
                      type="button"
                      onClick={() => setActiveStep(index)}
                      className={`w-full rounded-2xl border p-5 text-left transition-all ${
                        isActive
                          ? "border-[#FF5A1F] bg-white shadow-[0_12px_28px_-14px_rgba(255,90,31,0.3)]"
                          : "border-[#E8E0D6] bg-white/60 hover:bg-white"
                      }`}
                    >
                      <div className="mb-1 flex items-center gap-3">
                        <span
                          className={`inline-flex h-7 w-7 items-center justify-center rounded-full text-xs font-extrabold ${
                            isActive
                              ? "bg-[#FF5A1F] text-white"
                              : "bg-[#FFF0E6] text-[#E04812]"
                          }`}
                        >
                          {step.id}
                        </span>
                        <span className="text-base font-extrabold">{step.title}</span>
                      </div>
                      <p className="pl-10 text-sm leading-relaxed text-[#57534E]">
                        {step.desc}
                      </p>
                    </button>
                  );
                })}
              </div>

              <div className="rounded-[2rem] border border-[#FFE2CE] bg-[#FFF0E6] p-8 sm:p-10">
                <AnimatePresence mode="wait">
                  <motion.div
                    key={currentStep.id}
                    initial={{ opacity: 0, y: 10 }}
                    animate={{ opacity: 1, y: 0 }}
                    exit={{ opacity: 0, y: -10 }}
                    transition={{ duration: 0.24 }}
                  >
                    <p className="mb-3 text-xs font-extrabold uppercase tracking-wider text-[#E04812]">
                      {currentStep.previewLabel}
                    </p>
                    <div className="rounded-2xl bg-white p-6 shadow-sm">
                      <p className="mb-2 text-xs font-bold text-[#78716C]">
                        Langkah {currentStep.id} · {currentStep.short}
                      </p>
                      <p className="mb-3 text-xl font-extrabold tracking-tight text-[#1C1917]">
                        {currentStep.previewMain}
                      </p>
                      <p className="text-sm text-[#57534E]">{currentStep.previewSub}</p>
                    </div>
                  </motion.div>
                </AnimatePresence>
              </div>
            </div>
          </motion.div>
        </section>

        {/* Bottom CTA */}
        <section className="mx-auto max-w-6xl px-5 pb-20">
          <motion.div
            {...revealUp}
            className="flex flex-col justify-between gap-6 rounded-[2rem] bg-[#FF5A1F] p-8 text-white sm:flex-row sm:items-center sm:p-12"
          >
            <div>
              <h2 className="mb-2 text-2xl font-extrabold tracking-tight sm:text-3xl">
                Siap dipakai buat acara berikutnya?
              </h2>
              <p className="max-w-xl text-sm text-white/90 sm:text-base">
                Pasang APK Android-nya, colok TWS, dan rasain sendiri enaknya ngobrol lintas bahasa tanpa canggung.
              </p>
            </div>
            <Magnet>
              <a
                href="https://github.com/ghiffa08/HaiInterpreter/releases/latest/download/HaiInterpreter.apk"
                target="_blank"
                rel="noreferrer"
                className="inline-flex shrink-0 items-center gap-2 rounded-full bg-white px-6 py-3.5 text-sm font-extrabold text-[#1C1917] shadow-lg transition-transform hover:scale-[1.02]"
              >
                <Download className="h-4 w-4 text-[#FF5A1F]" aria-hidden="true" />
                Download APK Sekarang
              </a>
            </Magnet>
          </motion.div>
        </section>
      </main>

      <footer className="relative z-10 border-t border-[#E8E0D6] bg-[#F7F3EE] py-8 text-sm text-[#78716C]">
        <div className="mx-auto flex max-w-6xl flex-wrap items-center justify-between gap-4 px-5">
          <p>
            <strong className="text-[#1C1917]">HaiInterpreter</strong> (Hai 口译) · Komunikasi lintas bahasa yang natural.
          </p>
          <p>
            Dibuat oleh{" "}
            <a
              href="https://ghiffa.dev"
              target="_blank"
              rel="noreferrer"
              className="font-bold text-[#1C1917] transition-colors hover:text-[#FF5A1F]"
            >
              ghiffa.dev
            </a>
          </p>
        </div>
      </footer>
    </div>
  );
}
