// Logo mark (user, 2026-11-28): a rounded square with a half-circle notch in the middle of each side.
// The four rounded corners read as four leaves (yotsuba), the notches as a ticket; export.mjs cuts the pitch out of
// the centre, making it an arena seen from above (lobes = stands, notches = aisles).
// 100x100 box centred on the origin. Constraint: r + n <= 50, or the corner arc and the notch overlap.
function cloverTicket(c,{r=36,n=16}={}){const h=50;
 const d=`M${-h+r} ${-h}H${-n}A${n} ${n} 0 0 0 ${n} ${-h}H${h-r}A${r} ${r} 0 0 1 ${h} ${-h+r}V${-n}A${n} ${n} 0 0 0 ${h} ${n}V${h-r}A${r} ${r} 0 0 1 ${h-r} ${h}H${n}A${n} ${n} 0 0 0 ${-n} ${h}H${-h+r}A${r} ${r} 0 0 1 ${-h} ${h-r}V${n}A${n} ${n} 0 0 0 ${-h} ${-n}V${-h+r}A${r} ${r} 0 0 1 ${-h+r} ${-h}Z`;
 return `<path d="${d}" fill="${c}"/>`;}
