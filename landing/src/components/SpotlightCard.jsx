import { useRef, useState } from "react";

/**
 * ReactBits-inspired SpotlightCard: subtle warm spotlight follows pointer hover.
 */
export default function SpotlightCard({
  children,
  className = "",
  spotlightColor = "rgba(255, 90, 31, 0.12)",
}) {
  const cardRef = useRef(null);
  const [pos, setPos] = useState({ x: 0, y: 0 });
  const [opacity, setOpacity] = useState(0);

  const handleMouseMove = (e) => {
    if (!cardRef.current) return;
    const rect = cardRef.current.getBoundingClientRect();
    setPos({ x: e.clientX - rect.left, y: e.clientY - rect.top });
  };

  return (
    <article
      ref={cardRef}
      onMouseMove={handleMouseMove}
      onMouseEnter={() => setOpacity(1)}
      onMouseLeave={() => setOpacity(0)}
      className={`relative overflow-hidden rounded-3xl border border-[#E8E0D6] bg-white p-7 shadow-[0_12px_32px_-16px_rgba(28,25,23,0.08)] transition-colors duration-200 hover:border-[#F6C8B6] ${className}`}
    >
      <div
        aria-hidden="true"
        className="pointer-events-none absolute -inset-px transition-opacity duration-300"
        style={{
          opacity,
          background: `radial-gradient(420px circle at ${pos.x}px ${pos.y}px, ${spotlightColor}, transparent 65%)`,
        }}
      />
      <div className="relative z-10">{children}</div>
    </article>
  );
}
