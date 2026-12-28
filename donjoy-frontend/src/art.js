const symbols={
 pin:'<path d="M19 10c0 5-7 11-7 11S5 15 5 10a7 7 0 1 1 14 0Z"/><circle cx="12" cy="10" r="2.3"/>',
 time:'<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3.5 2"/>',
 change:'<path d="M3 7h17l-4-4M21 17H4l4 4"/>',
 right:'<path d="m9 5 7 7-7 7"/>',left:'<path d="m15 5-7 7 7 7"/>',down:'<path d="m6 9 6 6 6-6"/>',
 x:'<path d="m6 6 12 12M6 18 18 6"/>',
 ok:'<path d="m5 12 4.5 4.5L19 7"/>',
 cal:'<rect x="3" y="5" width="18" height="16" rx="3"/><path d="M3 10h18M8 3v4M16 3v4M8 14h1M12 14h1M16 14h1M8 17h1M12 17h1"/>',
 ticket:'<path d="M3 5a1 1 0 0 1 1-1h16a1 1 0 0 1 1 1v4a3 3 0 0 0 0 6v4a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1v-4a3 3 0 0 0 0-6zM15 4v2m0 4v4m0 4v2"/>',
 list:'<rect x="5" y="4" width="14" height="17" rx="2"/><path d="M9 4V2h6v2M9 10h6m-6 5h5"/>',
 info:'<circle cx="12" cy="12" r="9"/><path d="M12 11v5m0-9v.2"/>',
 court:'<rect x="2" y="5" width="20" height="14" rx="2"/><path d="M12 5v14M2 9h20M2 15h20"/>',
 arrow:'<path d="M4 12h16m-6-6 6 6-6 6"/>',
 search:'<circle cx="10" cy="10" r="7"/><path d="m15 15 6 6"/>',
 shield:'<path d="m12 2 8 3v7q0 6-8 10-8-4-8-10V5zM8 12l3 3 5-6"/>',
 shuttle:'<path d="m4 4 9-1 8 8-1 9-9-1-6-6z" opacity="0"/><path d="M4 14 8 3l4 1 2-1 7 7-1 3 1 3-11 4M4 14l6 6a4.3 4.3 0 1 1-6-6ZM6 16l7-12m-5 14 12-6M6 10l8 8"/>',
 user:'<circle cx="12" cy="8" r="4"/><path d="M4 21a8 8 0 0 1 16 0"/>'
};
function icon(name,size=18){
 return `<svg aria-hidden="true" width="${size}" height="${size}" viewBox="0 0 24 24" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" fill="none">${symbols[name]}</svg>`;
}
const logo='<svg viewBox="0 0 48 38" width="45" height="36" aria-hidden="true"><path fill="#245dfb" d="M10 3h19c19 0 18 22 2 29-5 2-8 3-15 3H2l11-17h10l-6 9c12 1 20-16 8-16H5Z"/><path fill="#6cbcff" d="M0 14h11l-5 7H0l4-4z"/><path fill="#245dfb" d="M27 14h-9l-2 3h9z"/></svg>';
const emptyArt=`<svg width="120" height="90" viewBox="0 0 120 90" aria-hidden="true">
<ellipse cx="59" cy="77" rx="38" ry="5" fill="#eff4fc"/>
<path d="M14 29h10m-5-5v10m74-19h7m-3-4v8M9 51h5m90-11h7" fill="none" stroke="#bdd3ff" stroke-linecap="round" stroke-width="2.5"/>
<g transform="rotate(12 70 43)"><rect x="44" y="15" width="46" height="54" rx="6" fill="#c4d8ff"/><rect x="48" y="19" width="38" height="48" rx="5" fill="#e2ecff"/></g>
<g transform="rotate(-13 57 46)"><rect x="30" y="17" width="51" height="57" rx="7" fill="#f4f8ff" stroke="#95b7fc" stroke-width="2"/><path d="M31 32h49" stroke="#9ebfff" stroke-width="2"/><path d="M42 13v9m26-9v9" stroke="#779ff6" stroke-width="4" stroke-linecap="round"/><path d="M41 43h26M41 51h19M41 59h12" stroke="#bfd4ff" stroke-width="4" stroke-linecap="round"/></g>
<circle cx="84" cy="61" r="15" fill="#558dff" stroke="white" stroke-width="3"/><path d="M78 61h12m-6-6v12" stroke="white" stroke-width="2.5" stroke-linecap="round"/></svg>`;
function art(id,sport){
 const ball=sport==='篮球'?`<g transform="translate(369 109) rotate(-27)"><circle r="91" fill="#ff923d"/><g stroke="#422449" stroke-width="5" fill="none"><path d="M-91 0H91M0-91V91M-68-61Q-5 0-68 61M68-61Q5 0 68 61"/></g><circle r="91" fill="url(#${id}shade)"/></g>`:
 `<g transform="translate(399 105) rotate(38)">
 <path d="M0 90v210" stroke="#0a226f" stroke-width="15"/><path d="M0 90v210" stroke="#b6d9ff" stroke-width="8"/>
 <ellipse cy="5" rx="86" ry="114" stroke="#0b328b" fill="none" stroke-width="14"/>
 <ellipse rx="86" ry="114" stroke="url(#${id}rim)" fill="url(#${id}net)" stroke-width="12"/>
 <ellipse rx="80" ry="108" stroke="#1c3d96" fill="none" stroke-width="3"/>
 <path d="M-80-44Q-68-95-25-109M70 66Q58 92 34 105" stroke="#c4fd4c" stroke-width="10" fill="none"/>
 <path d="M-84-24Q-74-99-17-112M32 105Q79 81 86 11" stroke="white" stroke-width="2.5" opacity=".85" fill="none"/>
 </g>`+(sport==='网球'?`<circle cx="223" cy="120" r="42" fill="#d5fc57"/><path d="M215 79q-46 52 19 81M261 104q-44-5-24-23" fill="none" stroke="white" stroke-width="4"/>`:
 `<g transform="translate(229 104) rotate(53)">
 <g fill="url(#${id}wing)" stroke="#b6d7ff" stroke-width=".65">
 ${Array.from({length:9},(_,i)=>`<path transform="rotate(${(i-4)*6} 0 45)" d="M-2 34-13-48Q-9-64 1-67L12-53 3 34Z"/>`).join('')}
 </g>
 <path d="M-34-13Q0-1 34-13L17 34H-17Z" fill="#2a71f2" opacity=".5"/>
 <g stroke="#ecfaff" fill="none" stroke-width="2.2">
 ${Array.from({length:9},(_,i)=>`<path d="M${(i-4)*8.5} -12L${(i-4)*4} 34"/>`).join('')}
 <path d="M-35-12Q0-2 35-12M-29 4Q0 13 29 4M-23 18Q0 26 23 18"/></g>
 <path d="M-18 30q18 4 36 0v14a18 18 0 0 1-36 0Z" fill="url(#${id}wing)"/>
 <path d="M-18 34q18 4 36 0v6q-18 4-36 0Z" fill="#102858"/><path d="M-18 30q18 4 36 0v4q-18 4-36 0Z" fill="#cbff53"/></g>`);
 return `<svg viewBox="0 0 560 200" class="art" aria-hidden="true" preserveAspectRatio="xMaxYMid meet">
 <defs><pattern id="${id}net" width="9" height="9" patternUnits="userSpaceOnUse"><path d="M0 9V0H9" stroke="#d9f4ff" stroke-width="1.8" fill="none" opacity=".85"/></pattern>
 <linearGradient id="${id}rim" x1="0" x2=".86" y2=".55"><stop stop-color="#b4eaff"/><stop offset=".5" stop-color="#4389ff"/><stop offset="1" stop-color="#102f77"/></linearGradient>
 <linearGradient id="${id}wing"><stop stop-color="#effbff"/><stop offset=".48" stop-color="#fff"/><stop offset="1" stop-color="#98baf4"/></linearGradient>
 <radialGradient id="${id}shade" cx=".3" cy=".24" r=".8"><stop stop-color="#fff5c3" stop-opacity=".48"/><stop offset=".6" stop-color="#ff7226" stop-opacity="0"/><stop offset="1" stop-color="#832a16" stop-opacity=".8"/></radialGradient></defs>
 <path fill="white" opacity=".08" d="M0 200 329 0H560V200Z"/>
 <path d="M15 200 399-15M116 200 455-10M141 136H560M287 0 560 187" fill="none" stroke="#fff" stroke-width="2" opacity=".2"/>
 <path d="M124 174 373 0H400L201 160ZM392 200 560 79V200Z" fill="#8bdcff" opacity=".23"/>
 <path d="M47 178 160 134M92 188l81-43M281 43 363 0M493 178l72-42" stroke="#adf652" stroke-width="3" fill="none"/>
 <path d="M-16 188 134 149M122 185l73-37M273 62l120-61M489 192l79-43" stroke="#fff" stroke-width="1.6" opacity=".7"/>
 ${ball}</svg>`;
}

export { icon, logo, emptyArt, art };
