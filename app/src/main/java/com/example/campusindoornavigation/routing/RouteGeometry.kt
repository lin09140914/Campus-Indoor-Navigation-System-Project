package com.example.campusindoornavigation.routing

import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.xml.sax.InputSource
import kotlin.math.*

private const val EPS = 1e-8
private const val SVG = "http://www.w3.org/2000/svg"
private data class P(val x: Double, val z: Double) {
    operator fun minus(b: P) = P(x-b.x, z-b.z)
    operator fun plus(b: P) = P(x+b.x, z+b.z)
    operator fun times(t: Double) = P(x*t, z*t)
    fun dot(b: P) = x*b.x+z*b.z
    fun cross(b: P) = x*b.z-z*b.x
    fun norm() = hypot(x,z)
}
private class Poly(val points: List<P>) {
    init { require(points.size >= 3 && points.all { it.x.isFinite() && it.z.isFinite() }) }
    val minX = points.minOf { it.x }; val maxX = points.maxOf { it.x }
    val minZ = points.minOf { it.z }; val maxZ = points.maxOf { it.z }
    val edges = points.indices.map { points[it] to points[(it+1)%points.size] }
    init { require(abs(edges.sumOf { (a,b) -> (a-points[0]).cross(b-points[0]) }) > 0.0) { "Degenerate polygon" } }
    fun overlaps(a: P,b: P) = max(a.x,b.x)+EPS >= minX && min(a.x,b.x)-EPS <= maxX &&
        max(a.z,b.z)+EPS >= minZ && min(a.z,b.z)-EPS <= maxZ
    fun contains(p: P): Boolean {
        if (!overlaps(p,p)) return false
        var inside = false
        for ((a,b) in edges) {
            if (onSegment(p,a,b)) return true
            if ((a.z > p.z) != (b.z > p.z) && p.x < a.x+(p.z-a.z)*(b.x-a.x)/(b.z-a.z)) inside = !inside
        }
        return inside
    }
    fun hits(a: P,b: P) = overlaps(a,b) && (contains(a) || contains(b) || edges.any { (c,d) -> intersects(a,b,c,d) })
}
private fun onSegment(p:P,a:P,b:P):Boolean {
    val ab=b-a; val ap=p-a; val len=ab.norm()
    if (len <= EPS) return ap.norm() <= EPS
    return abs(ab.cross(ap))/len <= EPS && ap.dot(ab)/len >= -EPS && ap.dot(ab)/len <= len+EPS
}
private fun orientation(a:P,b:P,c:P):Int {
    val v=b-a; val len=v.norm(); if (len <= EPS) return 0
    val x=v.cross(c-a)/len
    return if (x > EPS) 1 else if (x < -EPS) -1 else 0
}
private fun intersects(a:P,b:P,c:P,d:P):Boolean {
    if (onSegment(a,c,d) || onSegment(b,c,d) || onSegment(c,a,b) || onSegment(d,a,b)) return true
    return orientation(a,b,c)*orientation(a,b,d)<0 && orientation(c,d,a)*orientation(c,d,b)<0
}
// Split at every polygon-boundary crossing, then check the whole segment, not only endpoints/midpoint.
private fun covered(a:P,b:P,regions:List<Poly>):Boolean {
    val candidates=regions.filter { it.overlaps(a,b) }
    if (!candidates.any { it.contains(a) } || !candidates.any { it.contains(b) }) return false
    val v=b-a; val vv=v.dot(v)
    if (vv <= EPS*EPS) return true
    val cuts=mutableListOf(0.0,1.0)
    for (poly in candidates) for ((c,d) in poly.edges) {
        val w=d-c; val den=v.cross(w)
        if (den != 0.0) {
            val t=(c-a).cross(w)/den; val u=(c-a).cross(v)/den
            if (t in 0.0..1.0 && u in 0.0..1.0) cuts.add(t)
        }
        // Also split at collinear vertices; near-collinear extra cuts are harmless.
        for (p in listOf(c,d)) if (onSegment(p,a,b)) cuts.add(((p-a).dot(v)/vv).coerceIn(0.0,1.0))
    }
    cuts.sort()
    return cuts.zipWithNext().all { (l,r) -> r==l || candidates.any { it.contains(a+v*((l+r)/2)) } }
}

/** Same formula as Data_Specification section 2.4. A calibrated transform is required for metre graphs. */
data class RouteSvgTransform(val originX:Double,val originZ:Double,val scale:Double,val rotationDeg:Double) {
    init { require(listOf(originX,originZ,scale,rotationDeg).all { it.isFinite() } && scale>0) }
}
data class RouteFloorSvg(val floor:Int,val svg:String,val transform:RouteSvgTransform?=null)
private data class RoomOpening(val roomId:String,val a:P,val b:P,val tolerance:Double, val status:String) {
    fun contains(p:P):Boolean {
        val d=b-a; val length=d.norm()
        return length>0.0 && abs(d.cross(p-a))/length<=tolerance &&
            (p-a).dot(d)/length in -tolerance..(length+tolerance)
    }
}
private class FloorGeometry(val walls:List<Poly>,val regions:List<Poly>,
    val rooms:Map<String,List<Poly>>,val openings:List<RoomOpening>,val restricted:List<Poly>) {
    fun clear(a:P,b:P)=walls.none { it.hits(a,b) }
    fun walkable(a:P,b:P)=clear(a,b) && covered(a,b,regions)
}

/** Immutable, routing-internal geometry. No change to Graph/Route JSON contract. */
class RouteGeometry private constructor(private val graph:RouteGraph,private val floors:Map<Int,FloorGeometry>,
    val omittedCurvedRegions:Int, val approximatedCurvedRegions:Int) {
    internal fun requireMatches(g:RouteGraph) {
        require(graph.buildingId==g.buildingId && graph.mapVersion==g.mapVersion && graph.coordinateSystemId==g.coordinateSystemId &&
            graph.unit==g.unit && graph.status==g.status && graph.siteAccess==g.siteAccess &&
            floors.keys==g.nodes.map { it.floor }.toSet()) { "Geometry / Graph metadata mismatch" }
    }
    internal fun clear(a:RouteNode,b:RouteNode):Boolean {
        require(a.floor==b.floor)
        return floors.getValue(a.floor).clear(P(a.x,a.z),P(b.x,b.z))
    }
    private val graphNodes = graph.nodes.associateBy { it.id }
    private fun accessClear(a:P,b:P,blocked:List<RouteEdge>):Boolean =
        blocked.none { edge ->
            val from=graphNodes.getValue(edge.a); val to=graphNodes.getValue(edge.b)
            intersects(a,b,P(from.x,from.z),P(to.x,to.z))
        }
    // Access rules below are specific to this surveyed revision.
    internal val reviewed = graph.buildingId=="eng5" && graph.unit=="svg-unit" &&
        graph.mapVersion=="2026-12-11-eng5-building-site-draft1" &&
        graph.siteAccess?.profile=="conservative_public"

    private data class Restrictions(val fallback: List<RouteEdge>, val gates: List<RoomOpening>)

    // Only replace a blocked link when its restricted endpoint maps to an
    // opening or it crosses a surveyed gate. Unknown links stay conservative.
    private val restrictions by lazy {
        val closed = setOf("locked", "conditional", "not_reported", "non_public", "prohibited_alarm")
        val access = graph.siteAccess
        floors.mapValues { (level, floor) ->
            val gates = floor.openings.filter { it.status in closed }.toMutableSet()
            val fallback = access?.excludedEdges.orEmpty().filter { edge ->
                val a = graphNodes.getValue(edge.a)
                val b = graphNodes.getValue(edge.b)
                if (a.floor != level) return@filter false
                if (b.floor != level || edge.kind != "walk") return@filter true
                val hits = floor.openings.filter { opening ->
                    val restrictedDoor = listOf(a,b).any { node ->
                        (!node.publicNavigation || node.id in access?.blockedNodeIds.orEmpty()) &&
                            opening.contains(P(node.x,node.z)) &&
                            (opening.status in closed || (opening.roomId.isNotBlank() &&
                                graphNodes[opening.roomId]?.publicNavigation == false))
                    }
                    restrictedDoor || (opening.status == "conditional" &&
                        intersects(P(a.x,a.z),P(b.x,b.z),opening.a,opening.b))
                }
                gates.addAll(hits)
                hits.isEmpty()
            }
            Restrictions(fallback, gates.toList())
        }
    }

    // Cache only public-space bend pairs. Room-dependent visibility is never shared.
    private val visibility by lazy {
        floors.mapValues { java.util.concurrent.ConcurrentHashMap<Long,Boolean>() }
    }

    // Candidate bends only. Each entire leg is independently checked against the SVG.
    private val bends by lazy {
        floors.mapValues { (_,f) ->
            val corners=linkedSetOf<P>()
            for (wall in f.walls) {
                for (x in listOf(wall.minX-0.25,wall.maxX+0.25))
                    for (z in listOf(wall.minZ-0.25,wall.maxZ+0.25)) corners.add(P(x,z))
            }
            for (r in f.regions) corners.addAll(r.points)
            corners.filter { f.walkable(it,it) }
        }
    }

    internal fun approach(s:RoutePosition,nodes:Collection<RouteNode>):RouteApproach? {
        val f=floors[s.floor] ?: return null
        val start=P(s.x,s.z)
        if (!f.walkable(start,start)) return null
        if (f.restricted.any { it.contains(start) }) return null
        val limits = restrictions.getValue(s.floor)
        fun allowed(a:P,b:P) = f.restricted.none { it.hits(a,b) } && accessClear(a,b,limits.fallback) &&
            limits.gates.none { intersects(a,b,it.a,it.b) }
        val rooms=f.rooms.filterValues { polys -> polys.any { it.contains(start) } }.keys
        val forbidden=f.rooms.filterKeys { id -> graphNodes[id]?.publicNavigation==false ||
            id in graph.siteAccess?.blockedNodeIds.orEmpty() }.values.flatten()
        if (forbidden.any { it.contains(start) }) return null
        val excludedRooms=f.rooms.filterKeys { it !in rooms }.values.flatten().toHashSet()
        val regions=f.regions.filterNot { it in excludedRooms }
        fun legal(a:P,b:P)=allowed(a,b) && f.clear(a,b) && covered(a,b,regions)
        val targets=nodes.filter { it.floor==s.floor && it.publicNavigation &&
            it.id !in graph.siteAccess?.blockedNodeIds.orEmpty() &&
            (it.id !in f.rooms || it.id in rooms) }.sortedBy { it.id }
        val points=targets.map { P(it.x,it.z) }
        // A legal segment to the Euclidean nearest candidate attains the lower bound.
        val closest=points.indices.minByOrNull { (points[it]-start).norm() } ?: return null
        val q=points[closest]
        if (legal(start,q)) return RouteApproach(targets[closest],(q-start).norm(),
            listOf(s,RoutePosition(q.x,q.z,s.floor)))
        val goalOK=points.map { allowed(start,it) }
        val cache = if (rooms.isEmpty()) visibility.getValue(s.floor) else null
        val candidates=listOf(start)+bends.getValue(s.floor)
        val cost=DoubleArray(candidates.size){Double.POSITIVE_INFINITY}
        val prev=IntArray(candidates.size){-1}
        val queue=java.util.PriorityQueue<Pair<Double,Int>>(compareBy<Pair<Double,Int>>({it.first},{it.second}))
        cost[0]=0.0
        queue.add(0.0 to 0)
        var best=Double.POSITIVE_INFINITY
        var last=-1
        var goal=-1
        while (queue.isNotEmpty()) {
            val (d,i)=queue.remove()
            if (d>best) break
            if (d!=cost[i]) continue
            val a=candidates[i]
            var nearest=Double.POSITIVE_INFINITY
            for (j in points.indices) {
                if (!goalOK[j]) continue
                val b=points[j]
                val delta=(b-a).norm()
                nearest=min(nearest,delta)
                val total=d+delta
                if ((total<best || total==best && j<goal) && legal(a,b)) {
                    best=total; last=i; goal=j
                }
            }
            if (!nearest.isFinite() || d+nearest>=best) continue
            for (j in 1 until candidates.size) {
                val b=candidates[j]
                val total=d+(a-b).norm()
                if (total>=best || total>=cost[j]) continue
                if (points.indices.none { goalOK[it] && total+(points[it]-b).norm()<best }) continue
                val visible = if (cache == null || i == 0) legal(a,b) else {
                    val key = (min(i,j).toLong() shl 32) or max(i,j).toLong()
                    cache[key] ?: legal(a,b).also { if (cache.size < 32768) cache.putIfAbsent(key,it) }
                }
                if (!visible) continue
                prev[j]=i; cost[j]=total; queue.add(total to j)
            }
        }
        if (goal<0) return null
        val path=mutableListOf(points[goal])
        while (last>=0) { path.add(candidates[last]); last=prev[last] }
        return RouteApproach(targets[goal],best,path.asReversed().map { RoutePosition(it.x,it.z,s.floor) })
    }
    internal fun match(position:RoutePosition,nodes:Collection<RouteNode>,blocked:List<RouteEdge> = emptyList()):RouteNode? {
        if (reviewed && blocked==graph.siteAccess?.excludedEdges) return approach(position,nodes)?.node
        val floor=floors[position.floor] ?: return null
        val p=P(position.x,position.z)
        val gates=blocked.filter { graphNodes.getValue(it.a).floor==position.floor }
        return nodes.asSequence().filter { it.floor==position.floor }
            .sortedWith(compareBy<RouteNode> { hypot(it.x-p.x,it.z-p.z) }.thenBy { it.id })
            .firstOrNull { floor.walkable(p,P(it.x,it.z)) && accessClear(p,P(it.x,it.z),gates) }
    }
    internal fun validPosition(position:RoutePosition):Boolean {
        val f=floors[position.floor] ?: return false
        val p=P(position.x,position.z)
        return f.walkable(p,p)
    }
    /** Fallback: only a declared opening belonging to the unique containing room.
     * Do not snap to another room through a wall. The unmodelled in-room path is not rendered.
     */
    internal fun matchRoomDoor(position:RoutePosition,nodes:Collection<RouteNode>,
                               blocked:List<RouteEdge> = emptyList()):RouteNode? {
        if (reviewed && blocked==graph.siteAccess?.excludedEdges) return null
        val f=floors[position.floor] ?: return null
        val p=P(position.x,position.z)
        if (!f.walkable(p,p)) return null
        val room=f.rooms.entries.filter { (_,polys)->polys.any { it.contains(p) } }.singleOrNull()?.key ?: return null
        val openings=f.openings.filter { it.roomId==room }
        val gates=blocked.filter { graphNodes.getValue(it.a).floor==position.floor }
        return nodes.asSequence().filter { it.floor==position.floor && it.type=="door" }
            .filter { n -> val q=P(n.x,n.z); f.clear(q,q) && accessClear(p,q,gates) && openings.any { it.contains(q) } }
            .minWithOrNull(compareBy<RouteNode>{hypot(it.x-p.x,it.z-p.z)}.thenBy{it.id})
    }
    companion object {
        /** Supports current explicit M/L/H/V/Z wall polygons, polygon and rect.
         * Cubic walkable shapes use an inscribed chord polygon only when provably safe;
         * other curved regions are conservatively omitted.
         * Unsupported wall geometry and unapplied SVG transforms are rejected.
         */
        fun fromSvg(graph:RouteGraph,inputs:List<RouteFloorSvg>):RouteGeometry {
            require(inputs.map { it.floor }.toSet()==graph.nodes.map { it.floor }.toSet() && inputs.size==inputs.map { it.floor }.toSet().size) { "Missing or duplicate floor geometry" }
            val draft=graph.status=="draft" && graph.unit=="svg-unit"
            require(draft || (graph.status!="draft" && (graph.unit==null || graph.unit=="m") && !graph.coordinateSystemId.endsWith("_PENDING"))) { "Unsupported geometry coordinate system" }
            var omitted=0; var approximated=0
            val result=inputs.associate { input ->
                require(!input.svg.contains("<!DOCTYPE") && !input.svg.contains("<!ENTITY")) { "SVG DTD/entity declarations are forbidden" }
                val builder=DocumentBuilderFactory.newInstance().apply { isNamespaceAware=true; isExpandEntityReferences=false }.newDocumentBuilder()
                builder.setEntityResolver { _,_ -> throw IllegalArgumentException("External XML entity forbidden") }
                val root=builder.parse(InputSource(StringReader(input.svg))).documentElement
                require(root.namespaceURI==SVG && root.localName=="svg" && root.getAttribute("data-building-id")==graph.buildingId &&
                    root.getAttribute("data-map-version")==graph.mapVersion && root.getAttribute("data-floor").toIntOrNull()==input.floor) { "SVG / Graph metadata mismatch" }
                val vb=numbers(root.getAttribute("viewBox")); require(vb.size==4 && vb[2]>0 && vb[3]>0)
                val tr=if (draft) {
                    require(input.transform==null && vb[0]==0.0 && vb[1]==0.0) { "Draft SVG requires the current zero-origin drawing units" }
                    RouteSvgTransform(0.0,0.0,1.0,0.0)
                } else requireNotNull(input.transform) { "Calibrated floor transform required" }
                val theta=Math.toRadians(tr.rotationDeg); val cs=cos(theta); val sn=sin(theta)
                fun convert(p:P):P { val u=p.x-vb[0]; val v=p.z-vb[1]; return P(tr.originX+tr.scale*(u*cs-v*sn),tr.originZ+tr.scale*(u*sn+v*cs)) }
                val walls=mutableListOf<Poly>(); val regions=mutableListOf<Poly>()
                val rooms=mutableMapOf<String,MutableList<Poly>>()
                val openings=mutableListOf<RoomOpening>()
                val restricted=mutableListOf<Poly>()
                require(root.getAttribute("transform").isBlank())
                for (name in listOf("walls","rooms","corridors","stairs","elevators")) {
                    val layers=children(root).filter { it.getAttribute("id")==name }
                    require(layers.size==1) { "Missing or duplicate SVG layer: $name" }
                    fun visit(el:Element, inheritedRoom:String?=null, insideLockedFacility:Boolean=false) {
                        val lockedFacility = insideLockedFacility ||
                            ((name=="stairs" || name=="elevators") &&
                             el.getAttribute("data-connector-status")=="site-access-restricted" &&
                             el.getAttribute("data-site-status")=="locked" &&
                             el.getAttribute("data-public-navigation")=="false")
                        val room=if(name=="rooms") el.getAttribute("data-room-id").ifBlank { inheritedRoom ?: "" }.ifBlank { null } else null
                        require(el.getAttribute("transform").isBlank()) { "Unapplied SVG transform" }
                        when (el.localName) {
                            "g" -> children(el).forEach { visit(it,room,lockedFacility) }
                            "title","desc","metadata" -> Unit
                            "rect","polygon","path" -> {
                                val d=el.getAttribute("d")
                                if (name=="stairs" || name=="elevators") {
                                    // Only filled facility rectangles are walkable in the current contract; symbols are not floors.
                                    if (el.localName!="rect") return
                                }
                                if (el.localName=="path" && !d.trimEnd().endsWith("Z")) {
                                    require(name!="walls") { "Open wall path" }; return
                                }
                                val raw = if (el.localName=="path" && Regex("[CcQqAaSsTt]").containsMatchIn(d)) {
                                    require(name!="walls") { "Unsupported curved wall" }
                                    val safe=inscribedCubicPolygon(d)
                                    if (safe==null) { omitted++; return }
                                    approximated++; safe
                                } else shape(el)
                                val points=raw.map { convert(it) }
                                val poly=Poly(points)
                                if (name=="walls") walls.add(poly) else {
                                    regions.add(poly)
                                    if (lockedFacility) restricted.add(poly)
                                    if(room!=null) rooms.getOrPut(room){mutableListOf()}.add(poly)
                                }
                            }
                            else -> require(name!="walls") { "Unsupported wall element: ${el.localName}" }
                        }
                    }
                    visit(layers.single())
                }
                require(walls.isNotEmpty() && regions.isNotEmpty()) { "Missing wall or walkable geometry" }
                // The map declares physical opening coordinates separately from door-leaf graphics.
                // Unlabelled/malformed openings are deliberately ineligible for fallback.
                fun readOpenings(el:Element) {
                    if(el.getAttribute("transform").isNotBlank()) return
                    val room=el.getAttribute("data-room-id")
                    val axis=el.getAttribute("data-opening-axis").toIntOrNull()
                    val fixed=el.getAttribute("data-opening-fixed").toDoubleOrNull()
                    val lo=el.getAttribute("data-opening-min").toDoubleOrNull()
                    val hi=el.getAttribute("data-opening-max").toDoubleOrNull()
                    if(axis in listOf(0,1) && fixed!=null && lo!=null && hi!=null &&
                        fixed.isFinite() && lo.isFinite() && hi.isFinite() && lo<hi) {
                        val a=if(axis==0) P(lo,fixed) else P(fixed,lo)
                        val b=if(axis==0) P(hi,fixed) else P(fixed,hi)
                        openings.add(RoomOpening(room,convert(a),convert(b),0.001*tr.scale,el.getAttribute("data-site-status")))
                    }
                    children(el).forEach { readOpenings(it) }
                }
                children(root).filter { it.getAttribute("id")=="doors" }.forEach { readOpenings(it) }
                input.floor to FloorGeometry(walls,regions,rooms,openings,restricted)
            }
            return RouteGeometry(graph,result,omitted,approximated)
        }
    }
}
private fun children(el:Element):List<Element> = (0 until el.childNodes.length).mapNotNull { el.childNodes.item(it) as? Element }
private val number=Regex("[-+]?(?:\\d*\\.\\d+|\\d+\\.?\\d*)(?:[eE][-+]?\\d+)?")
private fun numbers(s:String):List<Double> {
    require(number.replace(s,"").all { it.isWhitespace() || it==',' }) { "Invalid SVG numeric list" }
    return number.findAll(s).map { it.value.toDouble().also { v -> require(v.isFinite()) } }.toList()
}
private fun shape(e:Element):List<P> = when(e.localName) {
    "rect" -> {
        fun attr(key:String,default:Double?=null)=e.getAttribute(key).let { if(it.isBlank() && default!=null) default else it.toDouble() }
        require(e.getAttribute("rx").isBlank() && e.getAttribute("ry").isBlank()) { "Rounded rect unsupported" }
        val x=attr("x",0.0); val y=attr("y",0.0); val w=attr("width"); val h=attr("height")
        require(w>0 && h>0); listOf(P(x,y),P(x+w,y),P(x+w,y+h),P(x,y+h))
    }
    "polygon" -> numbers(e.getAttribute("points")).let { a -> require(a.size>=6 && a.size%2==0); a.chunked(2).map { P(it[0],it[1]) } }
    "path" -> {
        val d=e.getAttribute("d")
        val token=Regex("[MLHVZ]|"+number.pattern)
        require(token.replace(d,"").all { it.isWhitespace() || it==',' }) { "Unsupported SVG path command" }
        val t=token.findAll(d).map { it.value }.toList(); require(t.firstOrNull()=="M" && t.lastOrNull()=="Z" && t.count { it=="M" }==1 && t.count { it=="Z" }==1)
        val p=mutableListOf<P>(); var i=0; var at=P(0.0,0.0)
        fun next():Double=t[i++].toDouble().also { require(it.isFinite()) }
        while(i<t.lastIndex) {
            at=when(val c=t[i++]) {
                "M","L" -> P(next(),next()); "H" -> P(next(),at.z); "V" -> P(at.x,next()); else -> error("Unsupported SVG command $c")
            }; p.add(at)
        }
        require(i==t.lastIndex); if(p.last()==p.first()) p.removeAt(p.lastIndex); p
    }
    else -> error("Unsupported polygon shape")
}

// For a convex polygon, a cubic may replace a chord by bulging strictly outward,
// within every other edge's interior half-plane. The chord polygon is then a
// conservative subset of the original filled shape. Unsupported shapes are omitted.
private fun inscribedCubicPolygon(d:String):List<P>? = runCatching {
    val token=Regex("[MLHVCZ]|"+number.pattern)
    require(token.replace(d,"").all { it.isWhitespace() || it==',' })
    val t=token.findAll(d).map { it.value }.toList()
    require(t.firstOrNull()=="M" && t.lastOrNull()=="Z" && t.count { it=="M" }==1 && t.count { it=="Z" }==1)
    val points=mutableListOf<P>(); val controls=mutableMapOf<Int,List<P>>()
    var i=0; var at=P(0.0,0.0)
    fun next()=t[i++].toDouble().also { require(it.isFinite()) }
    while(i<t.lastIndex) {
        at=when(t[i++]) {
            "M","L" -> P(next(),next())
            "H" -> P(next(),at.z)
            "V" -> P(at.x,next())
            "C" -> {
                require(points.isNotEmpty())
                val a=P(next(),next()); val b=P(next(),next()); val end=P(next(),next())
                controls[points.lastIndex]=listOf(a,b); end
            }
            else -> error("Unsupported curve")
        }
        points.add(at)
    }
    require(i==t.lastIndex && points.size>=3 && controls.isNotEmpty())
    if(points.last()==points.first()) points.removeAt(points.lastIndex)
    val poly=Poly(points)
    val signed=poly.edges.sumOf { (a,b) -> (a-points[0]).cross(b-points[0]) }
    val sign=if(signed>0) 1 else -1
    // Require strict convexity apart from collinear consecutive edges; every vertex
    // must lie on the interior side of each directed edge.
    for ((a,b) in poly.edges) require(points.all { sign*orientation(a,b,it)>=0 })
    for ((edge,cp) in controls) {
        val (a,b)=poly.edges[edge]
        require(cp.all { sign*orientation(a,b,it)<=0 })
        for ((j,e) in poly.edges.withIndex()) if(j!=edge) require(cp.all { sign*orientation(e.first,e.second,it)>=0 })
    }
    points.toList()
}.getOrNull()
