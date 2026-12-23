# Muscle map rendering

The existing MIT-licensed vector geometries are retained, not new anatomical drawings.
Male/female outlines use the pinned Jsplice MuscleMap geometry; a profile that has not
specified sex uses the separate neutral react-body-highlighter diagram. See both copyright
and license files beside the assets. The body outline and regions are only a schematic
exercise classification, never measured muscle activation.

Each view uses the union of actual vector bounds, with padding. The same transform is used
for drawing and inverse tap hit testing. Body paths are drawn below classified regions.
Paths of the same stable muscle group are united; if native union fails, the original
source paths are kept. Tap selection remains restricted to groups present in the summary.
Blue means primary, green assisting, neutral unassigned; saturation does not imply
physiological load. The history chart splits actual working-set counts into primary and
assisting portions. Exercise detail displays attributed muscles only, without synthetic
training counts.

Inspection: all six JSON vector assets were parsed with svgpathtools and verified to
contain bounded geometry; each profile pair covers all 14 registered muscle groups.
All 6 diagrams were rendered offline at 120×238 in light/dark palette using Inkscape
for visual inspection. This SVG rendering does not replicate Android path unions,
Compose layout or hit targets; on-device verification remains required.
