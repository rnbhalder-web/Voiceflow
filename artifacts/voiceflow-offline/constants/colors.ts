/**
 * Semantic design tokens for the mobile app.
 *
 * These tokens mirror the naming conventions used in web artifacts (index.css)
 * so that multi-artifact projects share a cohesive visual identity.
 *
 * Replace the placeholder values below with values that match the project's
 * brand. If a sibling web artifact exists, read its index.css and convert the
 * HSL values to hex so both artifacts use the same palette.
 *
 * To add dark mode, add a `dark` key with the same token names.
 * The useColors() hook will automatically pick it up.
 */

const colors = {
  light: {
    text: '#172033',
    tint: '#4B5FD6',

    // Core surfaces
    background: '#F7F8FC',
    foreground: '#172033',

    // Cards / elevated surfaces
    card: '#FFFFFF',
    cardForeground: '#172033',

    // Primary action color (buttons, links, active states)
    primary: '#4B5FD6',
    primaryForeground: '#ffffff',

    // Secondary / less-emphasis interactive surfaces
    secondary: '#EEF0FF',
    secondaryForeground: '#3949A5',

    // Muted / subdued elements (dividers, timestamps, placeholders)
    muted: '#F0F2F8',
    mutedForeground: '#70788E',

    // Accent highlights (badges, selected items, focus rings)
    accent: '#E5F8F1',
    accentForeground: '#087453',

    // Destructive actions (delete, error states)
    destructive: '#D95656',
    destructiveForeground: '#ffffff',

    // Borders and input outlines
    border: '#E1E5EF',
    input: '#D9DEEB',
  },

  dark: {
    text: '#F4F5FB',
    tint: '#8C99FF',
    background: '#121421',
    foreground: '#F4F5FB',
    card: '#1D2132',
    cardForeground: '#F4F5FB',
    primary: '#7786F4',
    primaryForeground: '#101326',
    secondary: '#252B4A',
    secondaryForeground: '#C9D0FF',
    muted: '#242838',
    mutedForeground: '#9AA2BA',
    accent: '#143B33',
    accentForeground: '#6CE3B6',
    destructive: '#E37777',
    destructiveForeground: '#1A1218',
    border: '#30364B',
    input: '#394058',
  },

  radius: 16,
};

export default colors;
