# Illustration Theme

## Background
The illustration theme is new and gaining adoption across Android. It contains
color tokens that were designed specifically for illustrations, as opposed to
the existing material color tokens (primary, primary container, etc.) that
apply to both system UI components (buttons, menus, etc.) in addition to
illustrations. Designers created this theme such that:
1. Changes to the material color tokens in the future do not impact
   illustrations. Ex: A change that may look good for a system UI component
   like a button may not look good for illustrations.
2. It gives designers more colors to choose from when creating illustrations
   compared to the existing material tokens.

The token names should not overlap or intersect with any existing names
in Settings. For now, this is being added directly to SettingsLib, but in the
long-term there are plans to put this theme into the material library itself as
it's not Settings-specific.

## Contact
For any questions or issues regarding the illustration theme, please contact:
lt-design-system-eng@google.com
