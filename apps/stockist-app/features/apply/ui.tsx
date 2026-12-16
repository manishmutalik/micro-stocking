/**
 * Small building blocks for the apply screens, sized for the stockist app (STK-02): 18px text, 56px
 * buttons and fields, pastel status pills with a word.
 *
 * Feature: apply. App: Stockist app. Rules: STK-02.
 */
import type { ReactNode } from "react";
import { Pressable, StyleSheet, Text, TextInput, View, type TextInputProps } from "react-native";
import { theme } from "../../theme";
import { languageNames, type Language } from "./strings";

/** The one main action on a screen. */
export function BigButton({
  label,
  onPress,
  disabled,
  secondary,
}: {
  readonly label: string;
  readonly onPress: () => void;
  readonly disabled?: boolean;
  readonly secondary?: boolean;
}) {
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityState={{ disabled }}
      disabled={disabled}
      onPress={onPress}
      style={[
        styles.button,
        secondary ? styles.buttonSecondary : styles.buttonPrimary,
        disabled && styles.disabled,
      ]}
    >
      <Text style={[styles.buttonText, secondary && styles.buttonTextSecondary]}>{label}</Text>
    </Pressable>
  );
}

/** A labelled text field. */
export function Field({
  label,
  hint,
  ...input
}: { readonly label: string; readonly hint?: string } & TextInputProps) {
  return (
    <View style={styles.field}>
      <Text style={styles.label}>{label}</Text>
      <TextInput
        accessibilityLabel={label}
        style={styles.input}
        placeholderTextColor={theme.color.textMuted}
        {...input}
      />
      {hint ? <Text style={styles.hint}>{hint}</Text> : null}
    </View>
  );
}

/** The colour families a pill can use. */
export type PillTone = "sage" | "butter" | "primary" | "rose";

const pillColours: Record<PillTone, { backgroundColor: string; color: string }> = {
  sage: { backgroundColor: theme.color.sageTint, color: theme.color.onSage },
  butter: { backgroundColor: theme.color.butterTint, color: theme.color.onButter },
  primary: { backgroundColor: theme.color.primaryTint, color: theme.color.onPrimary },
  rose: { backgroundColor: theme.color.roseTint, color: theme.color.onRose },
};

/** A status pill: tint background, deep text, always a word. */
export function Pill({ tone, label }: { readonly tone: PillTone; readonly label: string }) {
  const colours = pillColours[tone];
  return (
    <Text style={[styles.pill, { backgroundColor: colours.backgroundColor, color: colours.color }]}>
      {label}
    </Text>
  );
}

/** White card on the ivory background. */
export function Card({ children }: { readonly children: ReactNode }) {
  return <View style={styles.card}>{children}</View>;
}

/** Three chips to switch the language, each name in its own script. */
export function LanguageSwitch({
  value,
  onChange,
}: {
  readonly value: Language;
  readonly onChange: (l: Language) => void;
}) {
  return (
    <View style={styles.languages} accessibilityRole="radiogroup">
      {(Object.keys(languageNames) as Language[]).map((language) => (
        <Pressable
          key={language}
          accessibilityRole="radio"
          accessibilityState={{ checked: language === value }}
          onPress={() => onChange(language)}
          style={[styles.chip, language === value && styles.chipSelected]}
        >
          <Text style={styles.chipText}>{languageNames[language]}</Text>
        </Pressable>
      ))}
    </View>
  );
}

/** A red line for errors. */
export function ErrorText({ text }: { readonly text?: string }) {
  return text ? (
    <Text accessibilityRole="alert" style={styles.error}>
      {text}
    </Text>
  ) : null;
}

/** Shared text styles. */
export const text = StyleSheet.create({
  title: { fontSize: theme.size.title, lineHeight: 28, fontWeight: "700", color: theme.color.text },
  body: { fontSize: theme.size.body, lineHeight: theme.size.bodyLineHeight, color: theme.color.text },
  muted: { fontSize: 16, lineHeight: 24, color: theme.color.textMuted },
});

const styles = StyleSheet.create({
  button: {
    minHeight: theme.size.touchTarget,
    borderRadius: theme.size.radiusButton,
    alignItems: "center",
    justifyContent: "center",
    paddingHorizontal: 24,
  },
  buttonPrimary: { backgroundColor: theme.color.primary },
  buttonSecondary: { backgroundColor: theme.color.card, borderWidth: 1, borderColor: theme.color.outline },
  buttonText: { fontSize: theme.size.body, fontWeight: "600", color: theme.color.onPrimary },
  buttonTextSecondary: { color: theme.color.text },
  disabled: { opacity: 0.5 },
  field: { gap: 6 },
  label: { fontSize: 16, fontWeight: "500", color: theme.color.text },
  input: {
    minHeight: theme.size.touchTarget,
    borderRadius: 8,
    borderWidth: 1,
    borderColor: theme.color.outlineVariant,
    backgroundColor: theme.color.card,
    paddingHorizontal: 14,
    fontSize: theme.size.body,
    color: theme.color.text,
  },
  hint: { fontSize: 14, color: theme.color.textMuted },
  pill: {
    overflow: "hidden",
    borderRadius: 9999,
    paddingHorizontal: 12,
    paddingVertical: 4,
    fontSize: 14,
    fontWeight: "500",
  },
  card: {
    backgroundColor: theme.color.card,
    borderColor: theme.color.outline,
    borderWidth: 1,
    borderRadius: theme.size.radiusCard,
    padding: theme.size.pad,
    gap: 16,
  },
  languages: { flexDirection: "row", gap: 8 },
  chip: {
    minHeight: 44,
    paddingHorizontal: 14,
    justifyContent: "center",
    borderRadius: 9999,
    borderWidth: 1,
    borderColor: theme.color.outline,
    backgroundColor: theme.color.card,
  },
  chipSelected: { backgroundColor: theme.color.primaryTint, borderColor: theme.color.primary },
  chipText: { fontSize: 16, color: theme.color.text },
  error: { fontSize: 16, color: theme.color.onRose },
});
