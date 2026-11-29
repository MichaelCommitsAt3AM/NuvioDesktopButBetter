import { useEffect, useLayoutEffect, useRef, useState, type ReactNode } from 'react';
import { ChevronLeft, ChevronRight } from 'lucide-react';

export function HorizontalRail({ label, className = 'shelf-track', children, trackRef, scrollResetKey, onNearEnd }: { label: string; className?: string; children: ReactNode; trackRef?: React.RefObject<HTMLDivElement | null>; scrollResetKey?: string; /** Called while the rail is within about a screen of its end (or doesn't fill its width), to load more items. */ onNearEnd?: () => void }) {
  const track = useRef<HTMLDivElement>(null);
  const resolved = trackRef ?? track;
  const nearViewport = useRef(true);
  const [edges,setEdges] = useState({ start:true,end:true });
  const onNearEndRef = useRef(onNearEnd);
  onNearEndRef.current = onNearEnd;
  const measure = () => { const element = resolved.current; if (element && nearViewport.current) { const start=element.scrollLeft<=2,end=element.scrollLeft+element.clientWidth>=element.scrollWidth-2;setEdges(previous=>previous.start===start&&previous.end===end?previous:{start,end}); if (onNearEndRef.current && element.scrollLeft+element.clientWidth>=element.scrollWidth-element.clientWidth) onNearEndRef.current(); } };
  useEffect(() => {
    const element = resolved.current;
    if (!element) return;
    const homeRow = element.closest('.home-row');
    nearViewport.current = !homeRow || typeof IntersectionObserver === 'undefined';
    // Reading scrollWidth inside skipped content would force every offscreen
    // row to lay out, defeating content-visibility during Home activation.
    const visibility = homeRow && typeof IntersectionObserver !== 'undefined' ? new IntersectionObserver(entries => {
      nearViewport.current = entries.some(entry => entry.isIntersecting);
      if (nearViewport.current) measure();
    }, { root: element.closest('.main-area'), rootMargin: '600px 0px' }) : undefined;
    if (visibility) visibility.observe(homeRow!);
    const observer = new ResizeObserver(measure);
    observer.observe(element);
    measure();
    return () => { observer.disconnect(); visibility?.disconnect(); };
  }, [children]);
  // A new reset key (for example a changed Library sort) means the row holds a different
  // order, so return it to its first item instead of keeping the old scroll offset.
  const lastResetKey = useRef(scrollResetKey);
  useLayoutEffect(() => {
    if (lastResetKey.current === scrollResetKey) return;
    lastResetKey.current = scrollResetKey;
    const element = resolved.current;
    if (element) { element.scrollLeft = 0; measure(); }
  }, [scrollResetKey]);
  const page = (direction: number) => { const element = resolved.current; if (element) element.scrollBy({ left:direction * element.clientWidth * .85,behavior:matchMedia('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth' }); };
  const handleArrowClick = (direction: number) => (event: React.MouseEvent<HTMLButtonElement>) => {
    page(direction);
    // Pointer clicks leave focus behind, which keeps Home's :focus-within arrows visible
    // after the pointer leaves the rail. Keep focus for keyboard activation.
    if (event.detail > 0) event.currentTarget.blur();
  };
  return <div className="horizontal-rail"><div ref={resolved} className={className} onScroll={measure}>{children}</div><button className="rail-arrow rail-previous" disabled={edges.start} aria-label={`Scroll ${label} left`} onClick={handleArrowClick(-1)}><ChevronLeft size={24} /></button><button className="rail-arrow rail-next" disabled={edges.end} aria-label={`Scroll ${label} right`} onClick={handleArrowClick(1)}><ChevronRight size={24} /></button></div>;
}
