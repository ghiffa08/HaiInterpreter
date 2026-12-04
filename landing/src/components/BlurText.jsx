import { motion } from "motion/react";

/**
 * ReactBits-inspired BlurText: reveals words/phrases smoothly with blur + vertical settle.
 */
export default function BlurText({
  text,
  accentText = "",
  className = "",
  accentClassName = "text-[#FF5A1F]",
  delay = 0.05,
}) {
  const words = text.split(" ");
  const accentWords = accentText ? accentText.split(" ") : [];

  return (
    <h1 className={className}>
      {words.map((word, idx) => (
        <motion.span
          key={`w-${idx}`}
          initial={{ opacity: 0, filter: "blur(8px)", y: 14 }}
          animate={{ opacity: 1, filter: "blur(0px)", y: 0 }}
          transition={{
            duration: 0.45,
            delay: idx * delay,
            ease: [0.22, 1, 0.36, 1],
          }}
          className="inline-block mr-[0.26em]"
        >
          {word}
        </motion.span>
      ))}
      {accentWords.map((word, idx) => (
        <motion.span
          key={`a-${idx}`}
          initial={{ opacity: 0, filter: "blur(8px)", y: 14 }}
          animate={{ opacity: 1, filter: "blur(0px)", y: 0 }}
          transition={{
            duration: 0.45,
            delay: (words.length + idx) * delay,
            ease: [0.22, 1, 0.36, 1],
          }}
          className={`inline-block mr-[0.26em] ${accentClassName}`}
        >
          {word}
        </motion.span>
      ))}
    </h1>
  );
}
