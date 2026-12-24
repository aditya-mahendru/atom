package com.atom.app.orb

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

private const val PARTICLE_COUNT = 9_000
private const val FLOATS_PER_PARTICLE = 7
private const val STRIDE_BYTES = FLOATS_PER_PARTICLE * 4

// GLSL ES 1.00 - the exact language WebGL1 uses, so this is copied near-verbatim from
// design/atom-display-prototype.html's <script id="vs"> rather than translated; OpenGL ES 2.0
// compiles it unmodified, including gl_PointSize (only meaningful when drawing GL_POINTS, as
// below) and gl_PointCoord in the fragment shader (both core GLSL ES 1.00, no extension needed).
private const val PARTICLE_VERTEX_SHADER = """
precision highp float;
attribute vec3 aDir;attribute vec4 aSeed;
uniform vec2 uRes,uCenter;
uniform float uRadius,uPhase,uTime,uForm,uGreen,uSwirl,uLevel,uPx,uMute;
uniform vec3 uBands;
varying vec4 vCol;
vec3 ramp(vec3 a,vec3 b,vec3 c,float t){return t<.5?mix(a,b,t*2.):mix(b,c,t*2.-1.);}
void main(){
  float s=aSeed.x,ph=uPhase;
  float shell=s<.68?.86+.14*aSeed.y:.15+.7*pow(aSeed.y,.6);
  float a=ph*(.25+.35*aSeed.z)+uSwirl*(aDir.y*1.7+(1.-shell)*2.5);
  float cs=cos(a),sn=sin(a);
  vec3 d=vec3(cs*aDir.x-sn*aDir.z,aDir.y,sn*aDir.x+cs*aDir.z);
  float n=sin(d.x*3.1+ph*1.1)*sin(d.y*3.7-ph*.9)+sin(d.z*4.3+ph*.7+d.x*2.)*.6;
  float lat=abs(d.y);
  float band=mix(mix(uBands.x,uBands.y,smoothstep(.1,.5,lat)),uBands.z,smoothstep(.5,.95,lat));
  float spike=pow(abs(sin(atan(d.z,d.x)*5.+d.y*6.+ph*1.5)),3.);
  float r=shell*(1.+n*.085+uLevel*.16*(.5+.5*n)+band*(.10+.32*spike));
  vec3 p=d*r;
  float ember=step(.91,aSeed.w),life=fract(uTime*(.10+.12*aSeed.z)+s*7.);
  p=mix(p,p*(1.+life*.25)+vec3(sin(life*7.+s*40.)*.12,life*1.15,0.),ember);
  float persp=2.9/(2.9-p.z);
  vec2 orb=uCenter+p.xy*persp*uRadius;
  vec2 dust=vec2(fract(aSeed.y+sin(uTime*.05+s*20.)*.03),fract(aSeed.z+uTime*(.004+.010*aSeed.w)))*uRes;
  float f=smoothstep(s*.45,s*.45+.55,uForm);
  vec2 pos=mix(dust,orb,f);
  vec2 rel=pos-uCenter;float tw=(1.-f)*f*3.2;
  pos=uCenter+vec2(cos(tw)*rel.x-sin(tw)*rel.y,sin(tw)*rel.x+cos(tw)*rel.y);
  gl_Position=vec4(pos/uRes*2.-1.,0.,1.);
  float depth=smoothstep(-1.1,1.1,p.z);
  gl_PointSize=uPx*mix(1.6,(.9+2.3*aSeed.w*aSeed.w)*(.65+.6*depth),f)*(1.+uLevel*.25+band*.35);
  float heat=clamp(.16+.48*depth+.2*n+band*.45+uLevel*.18,0.,1.);
  vec3 warm=ramp(vec3(.62,.11,.03),vec3(1.,.43,.08),vec3(1.,.84,.50),heat);
  vec3 green=ramp(vec3(.01,.26,.15),vec3(.10,.78,.35),vec3(.74,1.,.56),heat);
  vec3 col=mix(warm,green,smoothstep(aSeed.y*.5,aSeed.y*.5+.5,uGreen));
  col=mix(col,vec3(dot(col,vec3(.3,.5,.2)))*.7,uMute);
  float al=(.24+.66*depth)*mix(1.,1.-life,ember);
  float da=step(.965,s)*(.20+.16*sin(uTime*.6+s*900.));
  vCol=vec4(col,mix(da,al,f));
}
"""

private const val PARTICLE_FRAGMENT_SHADER = """
precision mediump float;varying vec4 vCol;
void main(){float d=length(gl_PointCoord-.5)*2.;float a=smoothstep(1.,0.,d);gl_FragColor=vec4(vCol.rgb*vCol.a*a*a,1.);}
"""

private const val GLOW_VERTEX_SHADER = "attribute vec2 a;void main(){gl_Position=vec4(a,0,1);}"

private const val GLOW_FRAGMENT_SHADER = """
precision highp float;uniform vec2 uC;uniform float uR,uA;uniform vec3 uCol;
void main(){float d=length(gl_FragCoord.xy-uC)/uR;gl_FragColor=vec4(uCol*uA*(exp(-d*d*1.5)*.26+exp(-d*1.5)*.07),1.);}
"""

private val WARM = floatArrayOf(1f, 0.36f, 0.08f)
private val COOL_GREEN = floatArrayOf(0.08f, 0.72f, 0.30f)

/**
 * GLSurfaceView.Renderer port of design/atom-display-prototype.html's WebGL particle system - see
 * the shader constants above for why the GLSL itself needed no translation. [inputsProvider] and
 * [slotProvider] are read fresh every frame (called from the GL thread, not the UI thread) -
 * both must be cheap, synchronous reads (StateFlow.value or a @Volatile field), never anything
 * that blocks or makes a binder call.
 */
class OrbRenderer(
    private val orbState: OrbState,
    private val inputsProvider: () -> OrbInputs,
    private val slotProvider: () -> SlotRect,
) : GLSurfaceView.Renderer {
    private var particleProgram = 0
    private var glowProgram = 0
    private var particleBuffer = 0
    private var quadBuffer = 0

    private var aDir = 0
    private var aSeed = 0
    private var aQuad = 0
    private val particleUniforms = HashMap<String, Int>()
    private val glowUniforms = HashMap<String, Int>()

    private var viewportWidth = 0
    private var viewportHeight = 0
    private var lastFrameTimeNanos = 0L

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        particleProgram = buildProgram(PARTICLE_VERTEX_SHADER, PARTICLE_FRAGMENT_SHADER)
        glowProgram = buildProgram(GLOW_VERTEX_SHADER, GLOW_FRAGMENT_SHADER)

        aDir = GLES20.glGetAttribLocation(particleProgram, "aDir")
        aSeed = GLES20.glGetAttribLocation(particleProgram, "aSeed")
        aQuad = GLES20.glGetAttribLocation(glowProgram, "a")
        for (name in listOf(
            "uRes", "uCenter", "uRadius", "uPhase", "uTime", "uForm",
            "uGreen", "uSwirl", "uLevel", "uPx", "uMute", "uBands",
        )) {
            particleUniforms[name] = GLES20.glGetUniformLocation(particleProgram, name)
        }
        for (name in listOf("uC", "uR", "uA", "uCol")) {
            glowUniforms[name] = GLES20.glGetUniformLocation(glowProgram, name)
        }

        particleBuffer = uploadBuffer(generateParticleData())
        quadBuffer = uploadBuffer(floatArrayOf(-1f, -1f, 3f, -1f, -1f, 3f))

        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
        GLES20.glClearColor(0.043f, 0.027f, 0.024f, 1f)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportWidth = width
        viewportHeight = height
        GLES20.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        val dt = if (lastFrameTimeNanos == 0L) {
            0f
        } else {
            ((now - lastFrameTimeNanos) / 1_000_000_000.0).toFloat().coerceAtMost(0.05f)
        }
        lastFrameTimeNanos = now

        val inputs = inputsProvider()
        val slot = slotProvider()
        orbState.update(dt, inputs.talk, inputs.musicPlaying, inputs.muted, inputs.micLevel, slot.centerX, slot.centerY, slot.radius)

        val x = orbState.x
        val y = orbState.y
        val radius = orbState.r * (1f + orbState.band0 * 0.06f)
        val muteFade = orbState.mute * 0.8f

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        drawGlow(x, y, radius, muteFade)
        drawParticles(x, y, radius)
    }

    private fun drawGlow(x: Float, y: Float, radius: Float, muteFade: Float) {
        GLES20.glUseProgram(glowProgram)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadBuffer)
        GLES20.glEnableVertexAttribArray(aQuad)
        GLES20.glVertexAttribPointer(aQuad, 2, GLES20.GL_FLOAT, false, 0, 0)
        GLES20.glUniform2f(glowUniforms.getValue("uC"), x, y)
        GLES20.glUniform1f(glowUniforms.getValue("uR"), radius)
        GLES20.glUniform1f(
            glowUniforms.getValue("uA"),
            orbState.form * orbState.form * (0.8f + orbState.level * 0.6f + orbState.band0 * 0.4f) * (1f - muteFade),
        )
        GLES20.glUniform3f(
            glowUniforms.getValue("uCol"),
            WARM[0] + (COOL_GREEN[0] - WARM[0]) * orbState.green,
            WARM[1] + (COOL_GREEN[1] - WARM[1]) * orbState.green,
            WARM[2] + (COOL_GREEN[2] - WARM[2]) * orbState.green,
        )
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3)
    }

    private fun drawParticles(x: Float, y: Float, radius: Float) {
        GLES20.glUseProgram(particleProgram)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, particleBuffer)
        GLES20.glEnableVertexAttribArray(aDir)
        GLES20.glEnableVertexAttribArray(aSeed)
        GLES20.glVertexAttribPointer(aDir, 3, GLES20.GL_FLOAT, false, STRIDE_BYTES, 0)
        GLES20.glVertexAttribPointer(aSeed, 4, GLES20.GL_FLOAT, false, STRIDE_BYTES, 12)
        val u = particleUniforms
        GLES20.glUniform2f(u.getValue("uRes"), viewportWidth.toFloat(), viewportHeight.toFloat())
        GLES20.glUniform2f(u.getValue("uCenter"), x, y)
        GLES20.glUniform3f(u.getValue("uBands"), orbState.band0, orbState.band1, orbState.band2)
        GLES20.glUniform1f(u.getValue("uRadius"), radius)
        GLES20.glUniform1f(u.getValue("uPhase"), orbState.phase)
        GLES20.glUniform1f(u.getValue("uTime"), orbState.time)
        GLES20.glUniform1f(u.getValue("uForm"), orbState.form)
        GLES20.glUniform1f(u.getValue("uGreen"), orbState.green)
        GLES20.glUniform1f(u.getValue("uSwirl"), orbState.swirl)
        GLES20.glUniform1f(u.getValue("uLevel"), orbState.level)
        GLES20.glUniform1f(u.getValue("uPx"), maxOf(1.5f, orbState.r / 75f))
        GLES20.glUniform1f(u.getValue("uMute"), orbState.mute)
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, PARTICLE_COUNT)
    }

    private fun buildProgram(vertexSource: String, fragmentSource: String): Int {
        val vertexShader = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
        val fragmentShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vertexShader)
        GLES20.glAttachShader(program, fragmentShader)
        GLES20.glLinkProgram(program)
        val linked = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0)
        check(linked[0] != 0) { "Orb shader program failed to link: ${GLES20.glGetProgramInfoLog(program)}" }
        return program
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
        check(compiled[0] != 0) { "Orb shader failed to compile: ${GLES20.glGetShaderInfoLog(shader)}" }
        return shader
    }

    private fun uploadBuffer(data: FloatArray): Int {
        val handle = IntArray(1)
        GLES20.glGenBuffers(1, handle, 0)
        val buffer = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(data)
            position(0)
        }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, handle[0])
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, data.size * 4, buffer, GLES20.GL_STATIC_DRAW)
        return handle[0]
    }

    /** Same Fibonacci-sphere-ish distribution as the prototype's own particle-data generator. */
    private fun generateParticleData(): FloatArray {
        val data = FloatArray(PARTICLE_COUNT * FLOATS_PER_PARTICLE)
        val random = Random(0)
        for (i in 0 until PARTICLE_COUNT) {
            val yComponent = 1f - 2f * (i + 0.5f) / PARTICLE_COUNT
            val radial = sqrt((1f - yComponent * yComponent).coerceAtLeast(0f))
            val angle = i * 2.399963f
            val base = i * FLOATS_PER_PARTICLE
            data[base] = cos(angle) * radial
            data[base + 1] = yComponent
            data[base + 2] = sin(angle) * radial
            data[base + 3] = random.nextFloat()
            data[base + 4] = random.nextFloat()
            data[base + 5] = random.nextFloat()
            data[base + 6] = random.nextFloat()
        }
        return data
    }
}
