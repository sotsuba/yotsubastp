// Custom monoline logotype "yotsuba". Centre-line geometry: x-height 0..100, stroke SW, round caps.
// Every bowl is the same rounded square (radius R) as the logo mark's corners.
const SW=24,R=36,BW=84;
const bowl=x=>`M${x+R} 0H${x+BW-R}A${R} ${R} 0 0 1 ${x+BW} ${R}V${100-R}A${R} ${R} 0 0 1 ${x+BW-R} 100H${x+R}A${R} ${R} 0 0 1 ${x} ${100-R}V${R}A${R} ${R} 0 0 1 ${x+R} 0Z`;
const G={
 y:{w:BW,d:x=>`M${x} 0V${100-R}A${R} ${R} 0 0 0 ${x+R} 100H${x+BW-R}A${R} ${R} 0 0 0 ${x+BW} ${100-R}M${x+BW} 0V${158-R}A${R} ${R} 0 0 1 ${x+BW-R} 158H${x+30}`},
 o:{w:BW,d:x=>bowl(x)},
 t:{w:62,d:x=>`M${x+18} -42V${100-R}A${R} ${R} 0 0 0 ${x+18+R} 100H${x+62}M${x} 0H${x+58}`},
 s:{w:78,d:x=>`M${x+76} 0H${x+25}A25 25 0 0 0 ${x} 25A25 25 0 0 0 ${x+25} 50H${x+53}A25 25 0 0 1 ${x+78} 75A25 25 0 0 1 ${x+53} 100H${x+2}`},
 u:{w:BW,d:x=>`M${x} 0V${100-R}A${R} ${R} 0 0 0 ${x+R} 100H${x+BW-R}A${R} ${R} 0 0 0 ${x+BW} ${100-R}M${x+BW} 0V100`},
 b:{w:BW,d:x=>`M${x} -66V100${bowl(x)}`},
 a:{w:BW,d:x=>`${bowl(x)}M${x+BW} 0V100`},
};
// gap between centre-line boxes, per pair (optical spacing; round-round tighter than straight-straight)
const KERN={yo:34,ot:30,ts:34,su:38,ub:44,ba:40};
function logotypeWidth(){let x=0,p='';for(const ch of 'yotsuba'){if(p)x+=KERN[p+ch];x+=G[ch].w;p=ch;}return x;}
// draws the logotype with its x-height top at (x,y), x-height h px, colour c. Optional suffix (e.g. 'STP').
function logotype(x,y,h,c,suffix,sc){const k=h/100;let cx=0,p='',d='';
 for(const ch of 'yotsuba'){if(p)cx+=KERN[p+ch];d+=G[ch].d(cx);cx+=G[ch].w;p=ch;}
 const sfx=suffix?`<text x="${cx+SW/2+14}" y="${-SW/2+36}" font-family="BCS" font-size="52" letter-spacing="3" fill="${sc||c}">${suffix}</text>`:'';
 return `<g transform="translate(${x+SW/2*k} ${y+SW/2*k}) scale(${k})"><path d="${d}" fill="none" stroke="${c}" stroke-width="${SW}" stroke-linecap="round" stroke-linejoin="round"/>${sfx}</g>`;}
