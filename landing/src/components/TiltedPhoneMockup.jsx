import { useRef } from "react";
import { motion, useMotionValue, useSpring } from "motion/react";
import { ArrowLeft, Mic, Settings, Share2, Volume2 } from "lucide-react";

/**
 * ReactBits TiltedCard-inspired 3D Android phone mockup rendering the HaiInterpreter
 * Walkie-Talkie UI with custom conversation bubbles ("haloo ghiffa.dev" + Taiwan Mandarin).
 */
export default function TiltedPhoneMockup() {
  const frameRef = useRef(null);
  const rotateX = useSpring(useMotionValue(0), { stiffness: 180, damping: 20 });
  const rotateY = useSpring(useMotionValue(0), { stiffness: 180, damping: 20 });
  const scale = useSpring(1, { stiffness: 200, damping: 22 });

  const handleMouseMove = (e) => {
    if (!frameRef.current) return;
    const rect = frameRef.current.getBoundingClientRect();
    const offsetX = e.clientX - rect.left - rect.width / 2;
    const offsetY = e.clientY - rect.top - rect.height / 2;
    rotateX.set((-offsetY / (rect.height / 2)) * 7);
    rotateY.set((offsetX / (rect.width / 2)) * 7);
  };

  const handleMouseLeave = () => {
    rotateX.set(0);
    rotateY.set(0);
    scale.set(1);
  };

  return (
    <div
      className="relative flex items-center justify-center py-2 [perspective:1100px]"
      onMouseMove={handleMouseMove}
      onMouseEnter={() => scale.set(1.015)}
      onMouseLeave={handleMouseLeave}
    >
      <div
        aria-hidden="true"
        className="pointer-events-none absolute h-72 w-72 rounded-full bg-[#FF5A1F]/12 blur-3xl"
      />

      <motion.div
        ref={frameRef}
        style={{
          rotateX,
          rotateY,
          scale,
          transformStyle: "preserve-3d",
        }}
        initial={{ opacity: 0, y: 20 }}
        animate={{ opacity: 1, y: 0 }}
        transition={{ duration: 0.55, ease: [0.22, 1, 0.36, 1] }}
        className="relative mx-auto w-[290px] sm:w-[310px]"
      >
        {/* Hardware side buttons */}
        <span
          aria-hidden="true"
          className="absolute -right-[3px] top-28 h-11 w-[3px] rounded-r bg-[#44403C]"
        />
        <span
          aria-hidden="true"
          className="absolute -right-[3px] top-44 h-16 w-[3px] rounded-r bg-[#44403C]"
        />

        {/* Titanium phone bezel */}
        <div className="relative rounded-[2.85rem] border-[4px] border-[#292524] bg-[#1C1917] p-[9px] shadow-[0_32px_70px_-18px_rgba(28,25,23,0.34)]">
          {/* App viewport */}
          <div className="relative flex h-[565px] flex-col justify-between overflow-hidden rounded-[2.25rem] bg-[#F7F3EE] text-[#1C1917]">
            {/* Top Status + App Header */}
            <div>
              <div className="flex items-center justify-between px-5 pb-2 pt-3 text-[11px] font-bold text-[#1C1917]/80">
                <span>09.41</span>
                <span
                  aria-hidden="true"
                  className="h-2.5 w-2.5 rounded-full bg-[#1C1917]"
                />
                <span>5G · 92%</span>
              </div>

              {/* App Toolbar */}
              <div className="flex items-center justify-between px-4 py-2">
                <div className="flex items-center gap-2">
                  <span className="grid h-7 w-7 place-items-center rounded-full bg-[#FFF0E6] text-[#FF5A1F]">
                    <ArrowLeft className="h-3.5 w-3.5" aria-hidden="true" />
                  </span>
                  <span className="text-sm font-bold tracking-tight">Walkie</span>
                </div>

                <div className="flex items-center gap-2 text-[#1C1917]/75">
                  <span className="inline-flex items-center gap-1 rounded-full border border-[#FF5A1F]/40 bg-white px-2.5 py-0.5 text-[10px] font-bold text-[#E04812]">
                    <Mic className="h-2.5 w-2.5" aria-hidden="true" />
                    Phone Mic
                  </span>
                  <Share2 className="h-3.5 w-3.5" aria-hidden="true" />
                  <Settings className="h-3.5 w-3.5" aria-hidden="true" />
                </div>
              </div>

              {/* Orange Language Selector Pill */}
              <div className="mx-3.5 mt-1 grid grid-cols-2 gap-2 rounded-2xl bg-[#FF5A1F] p-2 shadow-sm">
                <div className="truncate rounded-xl bg-white px-3 py-1.5 text-center text-[11px] font-bold text-[#1C1917]">
                  Tionghoa (Taiwan)
                </div>
                <div className="truncate rounded-xl bg-white px-3 py-1.5 text-center text-[11px] font-bold text-[#1C1917]">
                  Indonesia
                </div>
              </div>
            </div>

            {/* Conversation Bubbles */}
            <div className="flex flex-1 flex-col justify-end gap-3 px-4 pb-5">
              {/* Bubble 1 (Input Indonesia) */}
              <div className="ml-auto flex max-w-[85%] items-center gap-2.5 rounded-2xl rounded-br-md bg-[#FF5A1F] px-3.5 py-2.5 text-white shadow-[0_8px_20px_-6px_rgba(255,90,31,0.45)]">
                <p className="text-[13px] font-semibold leading-snug">
                  haloo ghiffa.dev
                </p>
                <span className="grid h-7 w-7 shrink-0 place-items-center rounded-full bg-white/20">
                  <Volume2 className="h-3.5 w-3.5" aria-hidden="true" />
                </span>
              </div>

              {/* Bubble 2 (Translated Taiwan Mandarin) */}
              <div className="mr-auto flex max-w-[88%] items-center gap-2.5 rounded-2xl rounded-bl-md border border-[#E8E0D6] bg-white px-3.5 py-2.5 text-[#1C1917] shadow-sm">
                <div>
                  <p className="text-[13px] font-bold leading-snug">
                    哈囉 ghiffa.dev！很高興認識你
                  </p>
                  <p className="mt-0.5 text-[10px] font-semibold text-[#78716C]">
                    Tionghoa (Taiwan)
                  </p>
                </div>
                <span className="grid h-7 w-7 shrink-0 place-items-center rounded-full bg-[#FFF0E6] text-[#FF5A1F]">
                  <Volume2 className="h-3.5 w-3.5" aria-hidden="true" />
                </span>
              </div>
            </div>

            {/* Bottom Dual Mic Controls */}
            <div className="border-t border-[#E8E0D6] bg-white px-4 pb-4 pt-3">
              <div className="flex items-center justify-around">
                <div className="flex flex-col items-center gap-1">
                  <span className="grid h-11 w-11 place-items-center rounded-full bg-[#FF5A1F] text-white shadow-md">
                    <Mic className="h-5 w-5" aria-hidden="true" />
                  </span>
                  <span className="text-[9px] font-semibold text-[#78716C]">
                    Tionghoa (TW)
                  </span>
                </div>

                <div className="flex flex-col items-center gap-1">
                  <span className="grid h-9 w-9 place-items-center rounded-full bg-[#FFF0E6] text-[#1C1917]">
                    <Mic className="h-4 w-4" aria-hidden="true" />
                  </span>
                  <span className="text-[9px] font-semibold text-[#78716C]">
                    Automatic
                  </span>
                </div>

                <div className="flex flex-col items-center gap-1">
                  <span className="grid h-11 w-11 place-items-center rounded-full bg-[#FF5A1F] text-white shadow-md">
                    <Mic className="h-5 w-5" aria-hidden="true" />
                  </span>
                  <span className="text-[9px] font-semibold text-[#78716C]">
                    Indonesia
                  </span>
                </div>
              </div>

              {/* Android gesture pill */}
              <div
                aria-hidden="true"
                className="mx-auto mt-3 h-1 w-24 rounded-full bg-[#D6CBC0]"
              />
            </div>
          </div>
        </div>
      </motion.div>
    </div>
  );
}
