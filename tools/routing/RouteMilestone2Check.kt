package com.example.campusindoornavigation.routing

import java.io.File
import kotlin.math.abs
import kotlin.math.hypot

private fun g(nodes:List<RouteNode>,edges:List<RouteEdge>,draft:Boolean=false)=RouteGraph("test","v2",if(draft) "test_LOCAL_PENDING" else "test_LOCAL",nodes,edges,if(draft) "svg-unit" else "m",if(draft) "draft" else null)
private fun n(id:String,x:Double,z:Double,f:Int=1,type:String="walk")=RouteNode(id,x,z,f,type)
private fun places(g:RouteGraph)=RouteDestinations(g.buildingId,g.mapVersion,g.nodes.map { RouteLocation("L_${it.id}",it.id,it.floor,it.id,"room") })
private fun start(g:RouteGraph,x:Double,z:Double,f:Int=1)=RouteStart(g.buildingId,g.mapVersion,g.coordinateSystemId,RoutePosition(x,z,f),0.9,"2026-12-02T12:00:00Z")
private fun svg(g:RouteGraph,f:Int,wall:String,regions:String,viewBox:String="0 0 100 100")="""<svg xmlns="http://www.w3.org/2000/svg" data-building-id="${g.buildingId}" data-map-version="${g.mapVersion}" data-floor="$f" viewBox="$viewBox"><g id="walls">$wall</g><g id="rooms">$regions</g><g id="corridors"/><g id="stairs"/><g id="elevators"/></svg>"""
private fun rect(x:Number,y:Number,w:Number,h:Number)="""<rect x="$x" y="$y" width="$w" height="$h"/>"""
private fun wall(x:Number,y:Number,w:Number,h:Number)="""<path d="M $x,$y L ${x.toDouble()+w.toDouble()},$y L ${x.toDouble()+w.toDouble()},${y.toDouble()+h.toDouble()} L $x,${y.toDouble()+h.toDouble()} Z"/>"""
private var count=0
private fun checkCase(label:String,block:()->Unit) { block(); count++; println("PASS $label") }
private fun rejects(block:()->Unit) { check(runCatching(block).exceptionOrNull() is IllegalArgumentException) }
private fun synthetic() {
    val a=n("A",2.0,5.0); val b=n("B",7.0,5.0); val c=n("C",2.0,9.0)
    val d=n("D",7.0,9.0); val f=n("F",2.0,5.0,2)
    val graph=g(listOf(a,b,c,d,f),listOf(RouteEdge("A","B",5.0,"walk"),RouteEdge("A","C",4.0,"walk"),RouteEdge("C","D",5.0,"walk"),RouteEdge("D","B",4.0,"walk")))
    val wall=wall(5,0,1,8); val region=rect(0,0,12,12)
    val transform=RouteSvgTransform(0.0,0.0,1.0,0.0)
    val geometry=RouteGeometry.fromSvg(graph,listOf(RouteFloorSvg(1,svg(graph,1,wall,region),transform),RouteFloorSvg(2,svg(graph,2,wall(50,50,1,1),region),transform)))
    val planner=RoutePlanner(places(graph),geometry=geometry)
    fun route(x:Double,z:Double,goal:String="B",floor:Int=1,mode:String="any")=planner.findRoute(graph,start(graph,x,z,floor),"L_$goal",mode)
    checkCase("legacy exact-node behavior") { val p=RoutePlanner(places(graph)); check(p.findRoute(graph,start(graph,2.0,5.0),"L_A","any")!!.length==0.0); check(p.findRoute(graph,start(graph,4.9,5.0),"L_B","any")==null) }
    checkCase("nearest candidate across wall rejected; safe alternative route") { val r=route(4.9,5.0)!!; check(r.path.map{it.id}==listOf("A","C","D","B") && r.length==13.0) }
    checkCase("independent rectangle oracle: 625 localization points") {
        // In this rectangular fixture, intersect parameter intervals with [5,6] x [0,8].
        // This is independent of the production polygon-edge and point-in-polygon implementation.
        fun hits(x:Double,z:Double,node:RouteNode):Boolean {
            var lo=0.0; var hi=1.0
            for((origin,delta,bounds) in listOf(Triple(x,node.x-x,5.0 to 6.0),Triple(z,node.z-z,0.0 to 8.0))) {
                val (min,max)=bounds
                if(delta==0.0) { if(origin<min || origin>max) return false }
                else {
                    val t0=(min-origin)/delta; val t1=(max-origin)/delta
                    lo=maxOf(lo,minOf(t0,t1)); hi=minOf(hi,maxOf(t0,t1))
                    if(lo>hi) return false
                }
            }
            return true
        }
        var valid=0; var rejected=0
        for(i in 0..24) for(j in 0..24) {
            val x=i*0.5; val z=j*0.5
            val expected=graph.nodes.filter{it.floor==1 && !hits(x,z,it)}
                .minWithOrNull(compareBy<RouteNode>{hypot(it.x-x,it.z-z)}.thenBy{it.id})
            val actual=geometry.match(RoutePosition(x,z,1),graph.nodes)
            check(actual==expected) { "Rectangle matching mismatch at ($x,$z): expected $expected, got $actual" }
            val r=route(x,z)
            check(r?.path?.firstOrNull()==expected) { "Route source mismatch at ($x,$z)" }
            if(expected==null) rejected++ else valid++
        }
        println("  independent points: 625, matched=$valid, rejected=$rejected")
    }
    checkCase("same-floor match even when another floor has exact coordinates") { check(route(2.1,5.0,"A")!!.path.single().id=="A") }
    checkCase("wall interior returns null") { check(route(5.5,5.0)==null) }
    checkCase("wall boundary returns null") { check(route(5.0,5.0)==null) }
    checkCase("wall corner contact returns null") { check(route(5.0,8.0)==null) }
    checkCase("outside allowed regions returns null") { check(route(13.0,5.0)==null) }
    checkCase("unknown floor returns null") { check(route(2.0,5.0,floor=3)==null) }
    checkCase("disconnected real floors return null") { check(route(2.1,5.0,"F")==null) }
    checkCase("door/gap passes") { check(route(5.5,9.0,"D")!!.path.single().id=="D") }
    checkCase("invalid graph metadata rejected") { rejects { planner.findRoute(graph.copy(mapVersion="old"),start(graph,2.0,5.0),"L_A","any") } }
    checkCase("missing geometry floor rejected") { rejects { RouteGeometry.fromSvg(graph,listOf(RouteFloorSvg(1,svg(graph,1,wall,region),transform))) } }
    checkCase("metre transform required") { rejects { RouteGeometry.fromSvg(graph,listOf(RouteFloorSvg(1,svg(graph,1,wall,region)),RouteFloorSvg(2,svg(graph,2,wall,region)))) } }
    checkCase("unsupported wall SVG fails closed") { rejects { RouteGeometry.fromSvg(graph,listOf(RouteFloorSvg(1,svg(graph,1,"<path d='M 0,0 C 1,1 2,2 3,3 Z'/>",region),transform),RouteFloorSvg(2,svg(graph,2,wall,region),transform))) } }
    checkCase("DTD blocked") { rejects { RouteGeometry.fromSvg(graph,listOf(RouteFloorSvg(1,"<!DOCTYPE svg>"+svg(graph,1,wall,region),transform),RouteFloorSvg(2,svg(graph,2,wall,region),transform))) } }
    checkCase("ambiguous exact node remains rejected") { val gg=graph.copy(nodes=graph.nodes+n("X",2.0,5.0)); check(RoutePlanner(places(gg),geometry=geometry).findRoute(gg,start(gg,2.0,5.0),"L_A","any")==null) }
    checkCase("separate walkable polygons with gap cannot be joined") {
        val gg=g(listOf(n("X",8.0,1.0)),emptyList()); val ss=svg(gg,1,wall(50,50,1,1),rect(0,0,3,2)+rect(4,0,6,2)); val geo=RouteGeometry.fromSvg(gg,listOf(RouteFloorSvg(1,ss,transform)))
        check(RoutePlanner(places(gg),geometry=geo).findRoute(gg,start(gg,1.0,1.0),"L_X","any")==null)
    }
    checkCase("adjacent walkable polygons share doorway") {
        val gg=g(listOf(n("X",8.0,1.0)),emptyList()); val ss=svg(gg,1,wall(50,50,1,1),rect(0,0,3,2)+rect(3,0,7,2)); val geo=RouteGeometry.fromSvg(gg,listOf(RouteFloorSvg(1,ss,transform)))
        check(RoutePlanner(places(gg),geometry=geo).findRoute(gg,start(gg,1.0,1.0),"L_X","any")!!.length==0.0)
    }
    checkCase("segment grazing wall is rejected") {
        val gg=g(listOf(n("X",8.0,2.0)),emptyList()); val ss=svg(gg,1,wall(3,2,2,2),rect(0,0,10,10)); val geo=RouteGeometry.fromSvg(gg,listOf(RouteFloorSvg(1,ss,transform)))
        check(RoutePlanner(places(gg),geometry=geo).findRoute(gg,start(gg,1.0,2.0),"L_X","any")==null)
    }
    checkCase("calibrated nonzero viewBox rotation and scale") {
        val gg=g(listOf(n("X",98.0,202.0)),emptyList()); val ss=svg(gg,1,wall(20,20,1,1),rect(10,10,10,10),"10 10 100 100"); val geo=RouteGeometry.fromSvg(gg,listOf(RouteFloorSvg(1,ss,RouteSvgTransform(100.0,200.0,2.0,90.0))))
        check(RoutePlanner(places(gg),geometry=geo).findRoute(gg,start(gg,97.0,203.0),"L_X","any")!!.length==0.0)
    }
    checkCase("actual lobby curve uses conservative chord or is explicitly omitted") {
        val gg=g(listOf(n("X",920.0,200.0)),emptyList()); val lobby="""<path d="M 905.68,177.14667 H 1028.08 L 1029.36,181.38667 C 1046.71,242.571 1003.05,303.325 939.52,306.50667 L 935.12,306.58667 H 905.68 Z"/>"""
        val geo=RouteGeometry.fromSvg(gg,listOf(RouteFloorSvg(1,svg(gg,1,wall(50,50,1,1),rect(0,0,10,10)+lobby,"0 0 1122.6667 793.62665"),transform)))
        check(geo.omittedCurvedRegions+geo.approximatedCurvedRegions==1); println("  lobby chord=${geo.approximatedCurvedRegions}, omitted=${geo.omittedCurvedRegions}")
        if(geo.approximatedCurvedRegions==1) check(RoutePlanner(places(gg),geometry=geo).findRoute(gg,start(gg,925.0,205.0),"L_X","any")!=null)
    }
    val low=g(listOf(n("S",0.0,0.0),n("T1",1.0,0.0,1,"stair"),n("E1",2.0,0.0,1,"elev")),listOf(RouteEdge("S","T1",1.0,"walk"),RouteEdge("S","E1",2.0,"walk")),true)
    val high=g(listOf(n("T2",1.0,0.0,2,"stair"),n("E2",2.0,0.0,2,"elev"),n("G",3.0,0.0,2)),listOf(RouteEdge("T2","G",2.0,"walk"),RouteEdge("E2","G",1.0,"walk")),true)
    val parts=listOf(RouteDataset(low,places(low)),RouteDataset(high,places(high)))
    val cross=listOf(RouteEdge("T1","T2",5.0,"stair"),RouteEdge("E1","E2",2.0,"elev"))
    checkCase("merge floors without invented links") { val ds=RouteDataset.merge(parts); check(ds.graph.nodes.size==6 && ds.graph.edges.size==4); check(RoutePlanner(ds.destinations,true).findRoute(ds.graph,start(ds.graph,0.0,0.0),"L_G","any")==null) }
    val ds=RouteDataset.merge(parts,cross); val p=RoutePlanner(ds.destinations,true)
    fun crossRoute(mode:String)=p.findRoute(ds.graph,start(ds.graph,0.0,0.0),"L_G",mode)!!
    checkCase("cross-floor any selects minimum 5") { val r=crossRoute("any"); check(r.length==5.0 && r.floors==listOf(1,2) && r.transitions==listOf(RouteTransition("E1","E2","elev"))) }
    checkCase("cross-floor stair selects only stairs") { val r=crossRoute("stair"); check(r.length==8.0 && r.transitions.single().kind=="stair") }
    checkCase("cross-floor elev selects only elevator") { check(crossRoute("elev").length==5.0 && crossRoute("elev").transitions.single().kind=="elev") }
    checkCase("draft requires explicit opt in") { rejects { RoutePlanner(ds.destinations).findRoute(ds.graph,start(ds.graph,0.0,0.0),"L_G","any") } }
    checkCase("merge rejects version mismatch") { rejects { RouteDataset.merge(listOf(parts[0],parts[1].copy(graph=high.copy(mapVersion="old")))) } }
    checkCase("merge rejects walk cross-floor link") { rejects { RouteDataset.merge(parts,listOf(RouteEdge("S","G",3.0,"walk"))) } }
    checkCase("merge rejects wrong facility type") { rejects { RouteDataset.merge(parts,listOf(RouteEdge("T1","E2",3.0,"stair"))) } }
    checkCase("merge rejects duplicate edge") { rejects { RouteDataset.merge(parts,cross+cross.first()) } }
    checkCase("merge rejects duplicate floor") { rejects { RouteDataset.merge(listOf(parts[0],parts[0])) } }
    checkCase("validator rejects fabricated node") { val r=crossRoute("any"); check(!RouteValidator.isValid(ds.graph,r.copy(path=r.path.map{if(it.id=="E1") it.copy(x=99.0) else it}),"S","G","any")) }
    checkCase("validator rejects wrong cost") { val r=crossRoute("any"); check(!RouteValidator.isValid(ds.graph,r.copy(length=42.0),"S","G","any")) }
    checkCase("validator rejects missing transitions") { val r=crossRoute("any"); check(!RouteValidator.isValid(ds.graph,r.copy(transitions=emptyList()),"S","G","any")) }
    checkCase("validator rejects disallowed mode") { val r=crossRoute("any"); check(!RouteValidator.isValid(ds.graph,r.copy(mode="stair"),"S","G","stair")) }
    println("Synthetic: $count named checks PASS")
}

// The Python runner generates TSV from the exact checkout; no invented cross-floor edges.
private fun real(args:Array<String>) {
    require(args.size%2==0)
    val parts=mutableListOf<RouteDataset>(); val svgs=mutableListOf<RouteFloorSvg>()
    for (i in args.indices step 2) {
        val rows=File(args[i]).readLines().map { it.split('\t') }
        val m=rows.single{it[0]=="G"}; val dm=rows.single{it[0]=="C"}
        val g=RouteGraph(m[1],m[2],m[3],rows.filter{it[0]=="N"}.map{n(it[1],it[2].toDouble(),it[3].toDouble(),it[4].toInt(),it[5])},rows.filter{it[0]=="E"}.map{RouteEdge(it[1],it[2],it[3].toDouble(),it[4])},m[4],m[5])
        val d=RouteDestinations(dm[1],dm[2],rows.filter{it[0]=="D"}.map{RouteLocation(it[1],it[2],it[3].toInt(),it[4],it[5])})
        parts.add(RouteDataset(g,d)); svgs.add(RouteFloorSvg(g.nodes.first().floor,File(args[i+1]).readText()))
    }
    val ds=RouteDataset.merge(parts); val g=ds.graph; val geom=RouteGeometry.fromSvg(g,svgs); val p=RoutePlanner(ds.destinations,true,geom)
    var legalEdges=0; var blockedEdges=0; var matchChecks=0; var noMatch=0; var reachable=0; var unreachable=0; var ambiguous=0
    val nodes=g.nodes.associateBy { it.id }; val edges=g.edges.associateBy { setOf(it.a,it.b) }
    for(e in g.edges) {
        val a=nodes.getValue(e.a); val b=nodes.getValue(e.b)
        require(a.floor==b.floor) { "Draft fixture must not contain cross-floor edges" }
        if(geom.clear(a,b)) legalEdges++ else blockedEdges++
    }
    require(blockedEdges==0) { "Draft graph has $blockedEdges wall-touching edges; investigate map before sign-off" }
    require(g.nodes.all { geom.clear(it,it) }) { "Draft graph has nodes touching walls" }
    // Independent Dijkstra over the original map edges, NOT the planner's filtered adjacency.
    // The map geometry precheck above requires zero rejected edges for this specific draft.
    fun oracle(goal:String,mode:String):Map<String,Double> {
        val dist=g.nodes.associate { it.id to Double.POSITIVE_INFINITY }.toMutableMap()
        val remaining=dist.keys.toMutableSet(); dist[goal]=0.0
        while(remaining.isNotEmpty()) {
            val u=remaining.minByOrNull { dist.getValue(it) }!!
            val du=dist.getValue(u); if(!du.isFinite()) break
            remaining.remove(u)
            for(e in g.edges) {
                if(mode=="stair" && e.kind=="elev" || mode=="elev" && e.kind=="stair") continue
                val v=when(u) { e.a -> e.b; e.b -> e.a; else -> continue }
                if(v in remaining) dist[v]=minOf(dist.getValue(v),du+e.w)
            }
        }
        return dist
    }
    fun verify(r:Route?,source:RouteNode,goal:RouteLocation,mode:String,cost:Double) {
        if(!cost.isFinite()) { require(r==null) { "Unexpected route ${source.id} -> ${goal.id}" }; unreachable++; return }
        requireNotNull(r) { "Unexpected null ${source.id} -> ${goal.id} ($mode), expected cost $cost" }
        require(r.path.first()==source && r.path.last().id==goal.nodeId)
        require(r.path.zipWithNext().all { (a,b)->edges.containsKey(setOf(a.id,b.id)) && geom.clear(a,b) })
        require(abs(r.length-cost)<=1e-8*maxOf(1.0,abs(cost))) { "Wrong cost ${source.id} -> ${goal.id}: ${r.length}, expected $cost" }
        require(RouteValidator.isValid(g,r,source.id,goal.nodeId,mode))
        reachable++
    }
    val coordinateGroups=g.nodes.groupBy { Triple(it.floor,it.x,it.z) }
    val ambiguousGroups=coordinateGroups.values.filter{it.size>1}
    for(group in ambiguousGroups) println("Ambiguous exact coordinate: ${group.joinToString { it.id }}")
    // One destination on each floor; all nodes on that floor in all three modes.
    // A null is a failure when independent Dijkstra says the destination is reachable.
    for(part in parts) {
        val floor=part.graph.nodes.first().floor
        val goal=ds.destinations.locations.first { it.floor==floor }
        for(mode in listOf("any","stair","elev")) {
            val expected=oracle(goal.nodeId,mode)
            for(n in part.graph.nodes) {
                val r=p.findRoute(g,start(g,n.x,n.z,n.floor),goal.id,mode)
                if(coordinateGroups.getValue(Triple(n.floor,n.x,n.z)).size>1) {
                    require(r==null) { "Ambiguous exact coordinate must be rejected: ${n.id}" }; ambiguous++
                } else verify(r,n,goal,mode,expected.getValue(n.id))
            }
        }
        val expected=oracle(goal.nodeId,"any")
        for(n in part.graph.nodes) {
            val off=RoutePosition(n.x+0.1,n.z+0.1,n.floor)
            // Diagnostic sampling: real start truth is unknown, so null is counted,
            // not labelled PASS. Successful routes must match the selected node and oracle cost.
            val matched=geom.match(off,g.nodes)
            val r=p.findRoute(g,start(g,off.x,off.z,off.floor),goal.id,"any")
            val exact=coordinateGroups[Triple(off.floor,off.x,off.z)].orEmpty()
            if(exact.size>1) { require(r==null); ambiguous++ }
            else if(exact.size==1) verify(r,exact.single(),goal,"any",expected.getValue(exact.single().id))
            else if(matched!=null) {
                require(matched.floor==n.floor); matchChecks++
                verify(r,matched,goal,"any",expected.getValue(matched.id))
            } else { require(r==null); noMatch++ }
        }
        println("Real floor $floor: ${part.graph.nodes.size} exact starts x 3 modes; ${part.graph.nodes.size} off-node diagnostics")
    }
    if(parts.size>1) {
        for(part in parts) {
            val a=part.graph.nodes.first()
            for(dest in ds.destinations.locations.filter{it.floor!=a.floor}.groupBy{it.floor}.values.map{it.first()}) {
                for(mode in listOf("any","stair","elev")) {
                    require(p.findRoute(g,start(g,a.x,a.z,a.floor),dest.id,mode)==null)
                    unreachable++
                }
            }
        }
    }
    println("Real draft: floors=${parts.size}, nodes=${g.nodes.size}, edges=$legalEdges, blocked=$blockedEdges, oracle reachable=$reachable, expected unreachable=$unreachable, ambiguous exact queries=$ambiguous, off-node matches=$matchChecks, off-node no-match (diagnostic)=$noMatch, conservative curves=${geom.approximatedCurvedRegions}, omitted curves=${geom.omittedCurvedRegions}")

}
fun main(args:Array<String>) { synthetic(); if(args.isNotEmpty()) real(args) }
