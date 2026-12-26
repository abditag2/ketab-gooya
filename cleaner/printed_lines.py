"""Finds free-standing printed lines, such as the one above the footnotes. The app has the same in PrintedLines.kt."""
import cv2,numpy as np
def seps(gray):
    """Free-standing printed lines in the lower 85% of a page, straight or slightly tilted: heights as shares of the page"""
    h=int(round(620*gray.shape[0]/gray.shape[1])); g=cv2.resize(gray,(620,h),interpolation=cv2.INTER_AREA)
    bg=cv2.blur(g,(41,41)); ink=((g.astype(int)<bg.astype(int)-22)).astype(np.uint8)
    thick=cv2.dilate(ink,np.ones((3,1),np.uint8)); run=cv2.morphologyEx(thick,cv2.MORPH_OPEN,np.ones((1,31),np.uint8))
    run=cv2.morphologyEx(run,cv2.MORPH_CLOSE,np.ones((3,9),np.uint8))
    n,_,st,_=cv2.connectedComponentsWithStats(run,connectivity=8); out=[]
    for x,y,w,t,a in st[1:]:
        if w<50 or t>4+.03*w or y<.15*h or y+t>.96*h: continue
        u=ink[max(0,y-5):max(0,y-1),x:x+w]; d=ink[y+t+1:y+t+5,x:x+w]
        if u.size and d.size and u.mean()<.12 and d.mean()<.12: out.append((x/620,(x+w)/620,(y+t/2)/h))
    return sorted(out,key=lambda s:s[2])
