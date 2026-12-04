/**
 * Subtle warm ambient glow behind the canvas — clean, zero text overlap.
 */
export default function KineticBackdrop() {
  return (
    <div
      aria-hidden="true"
      className="pointer-events-none fixed inset-0 z-0 overflow-hidden select-none"
    >
      <div className="absolute -top-36 right-[-8%] h-[420px] w-[420px] rounded-full bg-[#FF5A1F]/[0.05] blur-3xl" />
      <div className="absolute top-[45%] -left-28 h-[360px] w-[360px] rounded-full bg-[#FFE2CE]/35 blur-3xl" />
    </div>
  );
}
