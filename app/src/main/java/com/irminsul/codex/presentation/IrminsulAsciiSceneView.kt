package com.irminsul.codex.presentation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import kotlin.math.*

internal class AsciiWallpaperAnimationClock {
    private var accumulatedMillis = 0L
    private var startedAtMillis: Long? = null

    fun start(nowMillis: Long) {
        if (startedAtMillis == null) startedAtMillis = nowMillis
    }

    fun pause(nowMillis: Long) {
        val started = startedAtMillis ?: return
        accumulatedMillis += (nowMillis - started).coerceAtLeast(0L)
        startedAtMillis = null
    }

    fun elapsedMillis(nowMillis: Long): Long {
        val active = startedAtMillis?.let { (nowMillis - it).coerceAtLeast(0L) } ?: 0L
        return accumulatedMillis + active
    }
}

internal const val ASCII_WALLPAPER_FRAME_INTERVAL_MS = 38L

/** Four ASCII environments hosted by the existing Compose wallpaper surface. */
internal class IrminsulAsciiSceneView(context: Context) : View(context) {
    enum class Scene { SAKURA_SUNSET, OCEAN, AURORA, MIDNIGHT }
    private val columns=112
    private var rows=0
    private var cellW=0f
    private var cellH=0f
    private var baseline=0f
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface=Typeface.MONOSPACE; textAlign=Paint.Align.LEFT }
    private val glyph=CharArray(1)
    private val sakuraPetalGlyphs = charArrayOf('.', ',', '\'', '`', '*')
    private var cache:Bitmap?=null
    private var dirty=true
    private var scene=Scene.SAKURA_SUNSET
    private var preview=false
    private var running=false
    private val animationClock = AsciiWallpaperAnimationClock()
    private var lastFrame=0L
    private val frame=object:Runnable {
        override fun run() {
            if(!running || !isAttachedToWindow || windowVisibility!=VISIBLE) return
            val now=SystemClock.uptimeMillis()
            if(now-lastFrame>=38L){lastFrame=now;invalidate()}
            postDelayed(this,ASCII_WALLPAPER_FRAME_INTERVAL_MS)
        }
    }
    fun configure(next:Scene,isPreview:Boolean){
        preview=isPreview
        if(scene!=next){scene=next;dirty=true;invalidate()}
        if(preview)pauseAnimation() else resumeAnimation()
    }
    fun resumeAnimation(){if(running||preview||!isAttachedToWindow||windowVisibility!=VISIBLE)return;running=true;animationClock.start(SystemClock.uptimeMillis());lastFrame=0L;post(frame)}
    fun pauseAnimation(){if(running)animationClock.pause(SystemClock.uptimeMillis());running=false;removeCallbacks(frame)}
    override fun onAttachedToWindow(){super.onAttachedToWindow();resumeAnimation()}
    override fun onDetachedFromWindow(){pauseAnimation();cache?.recycle();cache=null;dirty=true;super.onDetachedFromWindow()}
    override fun onWindowVisibilityChanged(visibility:Int){super.onWindowVisibilityChanged(visibility);if(visibility==VISIBLE)resumeAnimation() else pauseAnimation()}
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
        super.onSizeChanged(w,h,oldw,oldh);cache?.recycle();cache=null
        if(w<=0||h<=0){rows=0;dirty=true;return}
        cellW=w.toFloat()/columns;paint.textSize=cellW*1.55f
        val fm=paint.fontMetrics;cellH=(fm.descent-fm.ascent)*.88f;baseline=-fm.ascent*.88f
        rows=max(1,(h/cellH).toInt()+1)
        cache=Bitmap.createBitmap(w,h,Bitmap.Config.RGB_565);dirty=true
    }
    override fun onDraw(canvas:Canvas){
        super.onDraw(canvas);if(rows<=0)return
        val bitmap=cache?:return
        if(dirty){val staticCanvas=Canvas(bitmap);staticCanvas.drawColor(background());drawStatic(staticCanvas);dirty=false}
        canvas.drawBitmap(bitmap,0f,0f,null)
        val elapsed=animationClock.elapsedMillis(SystemClock.uptimeMillis())
        drawDynamic(canvas,elapsed/1000f)
    }
    private fun background()=when(scene){Scene.SAKURA_SUNSET->Color.rgb(20,11,24);Scene.OCEAN->Color.rgb(4,16,28);Scene.AURORA->Color.rgb(6,10,18);Scene.MIDNIGHT->Color.rgb(4,5,11)}
    private fun put(c:Canvas,x:Float,y:Float,char:Char,color:Int){if(char==' '||x<0f||x>=columns||y<0f||y>=rows)return;glyph[0]=char;paint.color=color;c.drawText(glyph,0,1,x*cellW,y*cellH+baseline,paint)}
    private fun hash(x:Int,y:Int):Float{var n=x*374761393+y*668265263;n=(n xor(n ushr 13))*1274126177;return ((n xor(n ushr 16))and 0x7fffffff)/2147483647f}
    private fun blend(a:Int,b:Int,t:Float):Int{val q=t.coerceIn(0f,1f);return Color.rgb((Color.red(a)*(1-q)+Color.red(b)*q).toInt(),(Color.green(a)*(1-q)+Color.green(b)*q).toInt(),(Color.blue(a)*(1-q)+Color.blue(b)*q).toInt())}
    private fun drawBlossom(c:Canvas,cx:Float,cy:Float,seed:Int){
        val pink=if(seed%3==0)Color.rgb(255,205,220) else Color.rgb(238,139,177)
        val shade=Color.rgb(184,87,137)
        put(c,cx,cy-1f,'*',pink)
        put(c,cx-1f,cy,'(',pink)
        put(c,cx,cy,'@',shade)
        put(c,cx+1f,cy,')',pink)
        put(c,cx,cy+1f,'*',pink)
        if(seed%2==0)put(c,cx+2f,cy-1f,'.',Color.rgb(255,224,230))
    }

    private fun drawStatic(c:Canvas){
        for(y in 0 until rows)for(x in 0 until columns){
            val nx=x.toFloat()/columns;val ny=y.toFloat()/rows
            when(scene){
                Scene.SAKURA_SUNSET->{val dx=x-columns*.5f;val dy=(y-rows*.62f)*cellH/cellW;val d=sqrt(dx*dx+dy*dy)/min(columns*.19f,rows*.13f)
                    if(ny<.72f&&d<1f)put(c,x.toFloat(),y.toFloat(),if(d<.55f)'@' else if(d<.85f)'%' else '*',if(d<.68f)Color.rgb(255,224,148) else Color.rgb(245,142,82))
                    else if(ny<.72f&&hash(x,y)<ny*.22f)put(c,x.toFloat(),y.toFloat(),if(ny<.28f)'.' else ':',blend(Color.rgb(34,18,44),Color.rgb(204,96,74),ny))}
                Scene.OCEAN->{val t=(ny/.12f).coerceIn(0f,1f);if(y<rows*.12f&&hash(x,y)>t*.55f)put(c,x.toFloat(),y.toFloat(),if(t<.3f)'~' else '.',blend(Color.rgb(168,240,248),Color.rgb(4,16,28),t*.85f))}
                Scene.AURORA->{if(y<rows*.72f&&hash(x,y)>.975f)put(c,x.toFloat(),y.toFloat(),'.',Color.rgb(212,226,245))}
                Scene.MIDNIGHT->{val d=abs(nx*.85f+ny*.55f-.72f);val density=exp(-d*d*26f)*(.35f+.65f*abs(sin(x*1.7f+y*.8f)));if(density>.24f)put(c,x.toFloat(),y.toFloat(),if(density>.56f)';' else '.',if(density>.48f)Color.rgb(112,82,148) else Color.rgb(54,62,108))}
            }
        }
        for(x in 0 until columns){val nx=x.toFloat()/columns
            when(scene){
                Scene.SAKURA_SUNSET->{val d=abs(nx-.5f);val peak=if(d<.36f)(1f-(d/.36f).pow(.75f))*.22f else 0f;val far=rows*(.68f-peak-sin(nx*9f)*.025f-cos(nx*19f)*.01f);val near=rows*(.76f-sin(nx*5.2f+1.1f)*.055f-sin(nx*14f)*.015f);for(y in far.toInt() until rows)put(c,x.toFloat(),y.toFloat(),if(y<near)':' else '#',if(y<near)Color.rgb(74,38,62) else Color.rgb(38,19,34))}
                Scene.OCEAN->{
                    val ridge=rows*(.84f-sin(nx*4.5f)*.055f-cos(nx*13f)*.025f)
                    for(y in ridge.toInt() until rows){
                        val depth=(y-ridge)/max(1f,rows-ridge)
                        val reef=sin(nx*31f+cos(nx*9f)*2f)
                        val glyph=when{
                            depth<.08f && reef>.45f -> '^'
                            depth<.2f && reef<-.55f -> ':'
                            depth>.55f && reef>.65f -> '#'
                            y<ridge+3 -> '_'
                            else -> '#'
                        }
                        put(c,x.toFloat(),y.toFloat(),glyph,if(depth>.55f)Color.rgb(10,37,49) else Color.rgb(17,66,76))
                    }
                }
                Scene.AURORA->{val ridge=rows*(.8f+sin(nx*6.4f)*.05f-abs(cos(nx*15f))*.045f);for(y in ridge.toInt() until rows)put(c,x.toFloat(),y.toFloat(),if(y<ridge+3)'/' else '#',Color.rgb(14,22,34))}
                else->Unit
            }
        }
        if(scene==Scene.SAKURA_SUNSET){
            // A foreground canopy with a trunk, primary limbs and fine twigs.
            val bark=Color.rgb(31,13,24)
            for(step in 0..34){
                val y=rows*.98f-step*rows*.018f
                val spread=step*.31f
                put(c,columns*.18f+spread,y,'#',bark)
                put(c,columns*.18f+spread+1f,y-1f,if(step%3==0)'/' else '#',bark)
                put(c,columns*.82f-spread,y,'#',bark)
                put(c,columns*.82f-spread-1f,y-1f,if(step%3==0)'\\' else '#',bark)
            }
            for(limb in 0 until 7){
                val side=if(limb%2==0)1f else -1f
                val originX=if(side>0f)columns*.19f else columns*.81f
                val originY=rows*(.76f-limb*.045f)
                val length=13f+(limb%3)*4f
                for(step in 0..24){
                    val p=step/24f
                    val x=originX+side*(p*length)
                    val y=originY-p*rows*.23f+sin(p*PI).toFloat()*2f
                    put(c,x,y,if(step%4==0)'/' else '-',bark)
                    if(step%6==0){
                        put(c,x+side*2f,y-1f,'/',bark)
                        put(c,x+side*3f,y-2f,'-',bark)
                    }
                }
                val tipX=originX+side*length
                val tipY=originY-rows*.23f
                for(cluster in 0 until 5){
                    val cx=tipX+side*((cluster-2)*2.4f)
                    val cy=tipY+((cluster%3)-1)*2.1f
                    drawBlossom(c,cx,cy,cluster+limb)
                }
            }
            for(cluster in 0 until 14){
                val x=8f+hash(cluster,11)*96f
                val y=rows*(.16f+hash(cluster,29)*.39f)
                drawBlossom(c,x,y,cluster)
            }
        }
    }
    private fun drawDynamic(c:Canvas,t:Float){
        when(scene){
            Scene.SAKURA_SUNSET->{
                for(i in 0 until 72){val y=(i*13f+t*(1.6f+i%4*.45f))%rows;val x=(i*17f+t*1.2f+sin(t*1.15f+i)*3.8f+columns*10)%columns;put(c,x,y,sakuraPetalGlyphs[i%5],if(i%3==0)Color.rgb(255,194,212) else Color.rgb(232,132,158))}
                for(i in 0 until 7){val x=(i*23f+t*(.35f+i*.04f))%(columns+18)-9;for(k in 0 until 18)put(c,x+k,rows*(.34f+i%3*.1f),if(k%4==0)'=' else '-',Color.rgb(242,168,140))}
            }
            Scene.OCEAN->{
                // Slowly shifting sunbeams descend from the surface.
                for(ray in 0 until 9){
                    val center=columns*(.08f+ray*.105f)+sin(t*.28f+ray*.8f)*2f
                    val width=1f+(ray%3)*.65f
                    for(y in 5 until (rows*.72f).toInt() step 2){
                        val drift=sin(t*.22f+ray+y*.035f)*2.2f
                        val x=center+drift+(y-5)*(.035f+(ray%2)*.018f)
                        for(edge in -1..1)if(abs(edge)<=width.toInt())
                            put(c,x+edge,y.toFloat(),if((y+ray)%5==0)'|' else '.',Color.argb((25+(1f-y.toFloat()/rows)*35).toInt(),75,185,207))
                    }
                }
                for(r in 0 until 6)for(y in 4 until (rows*(.48f+(r%2)*.16f)).toInt() step 2){val x=columns*(.12f+r*.16f)+sin(t*.4f+r)*3.5f+(y-4)*.16f;put(c,x,y.toFloat(),if(y%4==0)':' else '.',Color.rgb(64,168,192))}
                for(i in 0 until 6)for(h in 0 until 28){val x=if(i<3)6+i*6 else columns-20+(i-3)*7;val sway=sin(t*1.1f+h*.25f+i)*h*.18f;put(c,x+sway,(rows-6-h).toFloat(),if(sway>.3f)')' else if(sway<-.3f)'(' else '|',Color.rgb(22,108,102))}
                for(i in 0 until 9){val x=((i*19f+t*(2.4f+i%3)*if(i%2==0)1 else -1)%columns+columns)%columns;val y=rows*(.28f+i%5*.1f)+sin(t*1.8f+i)*.8f;val fish=if(i%2==0)"><>" else "<><";fish.forEachIndexed{k,ch0->put(c,(x+k)%columns,y,ch0,Color.rgb(122,214,224))}}
                for(i in 0 until 4){
                    val x=columns*(.17f+i*.22f)+sin(t*.32f+i*1.7f)*2.5f
                    val y=rows*(.22f+i*.105f)+cos(t*.42f+i)*3f
                    val jelly=if(i%2==0)"(_._)" else "(. .)"
                    jelly.forEachIndexed{k,ch0->put(c,x-2+k,y,ch0,Color.rgb(172,232,255))}
                    for(tentacle in -2..2)for(q in 1..6){
                        val sway=sin(t*1.5f+tentacle*.7f+q*.35f+i)*.7f
                        put(c,x+tentacle+sway,y+q,if(q%2==0)'~' else '|',Color.rgb(64,168,192))
                    }
                }
                for(i in 0 until 58){val x=i*37%columns+sin(t*.6f+i)*1.2f;val y=((i*13f-t*(.4f+i%4*.15f))%rows+rows)%rows;put(c,x,y,if(i%4==0)'*' else '.',Color.rgb(92,184,204))}
            }
            Scene.AURORA->{
                for(i in 0 until 140){val x=(i*47%columns).toFloat();val y=(i*31%max(1,(rows*.72f).toInt())).toFloat();val tw=.5f+.5f*sin(t*1.4f+i);if(tw>.35f)put(c,x,y,if(tw>.85f)'+' else '.',Color.rgb(150,205,220))}
                for(x in 0 until columns){val nx=x.toFloat()/columns;val top=rows*.46f+sin(nx*5.2f+t*.42f)*6.5f+cos(nx*9.8f-t*.28f)*3.8f;val env=sin(nx.toDouble()*PI).coerceAtLeast(0.0).pow(0.65).toFloat();for(d in 0 until (rows*.34f).toInt() step 2){val v=(1f-d/(rows*.34f)).pow(1.45f)*env*(.65f+.35f*sin(nx*14f+t*.7f));if(v>.14f)put(c,x.toFloat(),top-d*.55f,":-=+*#"[((v*7).toInt()).coerceIn(0, 5)],if(d<rows*.11f)Color.rgb(62,224,162) else Color.rgb(72,206,228))}}
            }
            Scene.MIDNIGHT->for(i in 0 until 190){val x=(i*47%columns+t*.16f)%columns;val y=(i*31%rows).toFloat();val tw=.55f+.45f*sin(t*(.9f+i%3*.5f)+i);put(c,x,y,if(i%9==0&&tw>.75f)'*' else if(i%3==0)'+' else '.',Color.rgb((150+70*tw).toInt(),(165+65*tw).toInt(),255))}
        }
    }
}

// Keep thumbnail previews legible without changing the full-size scene renderer.
internal fun asciiPreviewLuminance(luminance: Float): Float =
    kotlin.math.sqrt(luminance.coerceIn(0f, 1f)).coerceAtLeast(0.1f)

internal fun asciiGlyphForLuminance(luminance: Float): Char {
    val ramp = " .,:-~=+*#%@"
    val normalized = luminance.coerceIn(0f, 1f)
    val index = (normalized * (ramp.length - 1)).roundToInt()
    return ramp[index]
}
