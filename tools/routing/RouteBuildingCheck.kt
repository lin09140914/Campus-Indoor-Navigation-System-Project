package com.example.campusindoornavigation.routing

import java.io.File
import java.util.PriorityQueue
import kotlin.math.abs

private fun start(g:RouteGraph,x:Double,z:Double,floor:Int)=RouteStart(g.buildingId,g.mapVersion,g.coordinateSystemId,RoutePosition(x,z,floor),0.9,"2026-12-09T00:00:00Z")
private fun permits(mode:String,kind:String)=!(mode=="stair"&&kind=="elev"||mode=="elev"&&kind=="stair")
private fun oracle(g:RouteGraph,source:String,mode:String,geom:RouteGeometry?):Map<String,Double>{
    val nodes=g.nodes.associateBy{it.id}
    val adj=nodes.keys.associateWith{mutableListOf<Pair<String,Double>>()}
    for(e in g.edges){
        if(!permits(mode,e.kind))continue
        val a=nodes.getValue(e.a);val b=nodes.getValue(e.b)
        if(geom!=null&&(!geom.clear(a,a)||!geom.clear(b,b)||a.floor==b.floor&&!geom.clear(a,b)))continue
        adj.getValue(e.a).add(e.b to e.w);adj.getValue(e.b).add(e.a to e.w)
    }
    val d=mutableMapOf(source to 0.0)
    val q=PriorityQueue(compareBy<Pair<String,Double>>{it.second});q.add(source to 0.0)
    while(q.isNotEmpty()){
        val (u,du)=q.remove();if(d[u]!=du)continue
        for((v,w) in adj.getValue(u)){val cost=du+w;if(cost<(d[v]?:Double.POSITIVE_INFINITY)){d[v]=cost;q.add(v to cost)}}
    }
    return d
}
private fun building(dir:File,fixture:File,withGeometry:Boolean){
    val (g,d)=readFixture(fixture)
    val open=g.openIds()
    check(g.edges.all { it.a in open && it.b in open })
    val ids=listOf("L_B105","L_A211","L_A309","L_A417","L_F5-STAIR-A-EAST")
    val goals=ids.map { id -> d.locations.single { it.id==id && it.publicNavigation && it.nodeId in open } }
    val geom=if(withGeometry) RouteGeometry.fromSvg(g,(1..5).map{RouteFloorSvg(it,File(dir,"svg/floor-$it.svg").readText())}) else null
    val planner=RoutePlanner(d,true,geom)
    val nodes=g.nodes.associateBy{it.id}
    var checked=0;var reachable=0;var unreachable=0
    for(mode in listOf("any","stair","elev"))for(from in 1..5){
        val source=nodes.getValue(if(from==1) "F1-C-003" else goals[from-1].nodeId)
        val cost=oracle(g,source.id,mode,geom)
        for(to in 1..5){
            if(from==to)continue
            val target=goals[to-1]
            val result=planner.findRoute(g,start(g,source.x,source.z,source.floor),target.id,mode)
            val expected=cost[target.nodeId]
            if(expected==null){check(result==null){"Unexpected route: $from->$to $mode"};unreachable++}
            else{
                val route=checkNotNull(result){"Unexpected null: $from->$to $mode"}
                check(abs(route.length-expected)<=1e-8*maxOf(1.0,abs(expected))) {"Wrong cost: $from->$to $mode"}
                check(RouteValidator.isValid(g,route,source.id,target.nodeId,mode))
                if(geom!=null)check(route.path.zipWithNext().all{(a,b)->a.floor!=b.floor||geom.clear(a,b)})
                reachable++
            }
            if(from==5||to==5)check(result==null){"RF unexpectedly connected"}
            else check(result!=null){"Expected public route $from->$to ($mode)"}
            if(from==1 && to==4) println("$mode to A417: ${result?.length}, ${result?.transitions}")
            checked++
        }
    }
    println("PASS ${dir.name}, geometry=$withGeometry: $checked A*/Dijkstra comparisons, reachable=$reachable, unreachable=$unreachable")
}
private fun matching(){
    val nodes=listOf(RouteNode("D",8.0,1.0,1,"door"),RouteNode("OTHER",6.0,1.0,1,"door"),RouteNode("G",9.0,1.0,1,"walk"))
    val g=RouteGraph("test","v1","test_LOCAL_PENDING",nodes,emptyList(),"svg-unit","draft")
    val d=RouteDestinations("test","v1",nodes.map{RouteLocation("L_${it.id}",it.id,1,it.id,"room")})
    val svg="""<svg xmlns="http://www.w3.org/2000/svg" data-building-id="test" data-map-version="v1" data-floor="1" viewBox="0 0 20 20">
    <g id="walls"><rect x="4" y="0" width="1" height="3"/></g>
    <g id="rooms"><g data-room-id="R"><rect x="0" y="0" width="10" height="10"/></g><g data-room-id="OTHER"><rect x="5.5" y="0" width="1" height="2"/></g></g>
    <g id="corridors"/><g id="stairs"/><g id="elevators"/>
    <g id="doors"><g data-room-id="R" data-opening-axis="0" data-opening-fixed="1" data-opening-min="7.5" data-opening-max="8.5"/><g data-room-id="OTHER" data-opening-axis="0" data-opening-fixed="1" data-opening-min="5.5" data-opening-max="6.5"/></g></svg>"""
    val geometry=RouteGeometry.fromSvg(g,listOf(RouteFloorSvg(1,svg)))
    val p=RoutePlanner(d,true,geometry)
    fun query(x:Double,z:Double,goal:String="D")=p.findRouteDetailed(g,start(g,x,z,1),"L_$goal","any")
    val snapped=query(1.0,1.0) as RouteSearchResult.Success
    check(snapped.matchKind==RouteMatchKind.ROOM_DOOR&&snapped.route.path.single().id=="D")
    check(query(4.5,1.0)==RouteSearchResult.PositionFailure(RoutePositionError.INVALID_AREA))
    check(query(11.0,1.0)==RouteSearchResult.PositionFailure(RoutePositionError.INVALID_AREA))
    check(query(1.0,1.0,"G")==RouteSearchResult.NoRoute)
    check((query(8.0,1.0) as RouteSearchResult.Success).matchKind==RouteMatchKind.EXACT)
    check((query(7.9,1.0) as RouteSearchResult.Success).matchKind==RouteMatchKind.DIRECT)
    check(p.findRoute(g,start(g,4.5,1.0,1),"L_D","any")==null)
    println("PASS 7 matching/error/legacy checks, including exclusion of nearer unrelated room door")
}
fun main(args:Array<String>){
    matching()
    if(args.size==2){
        for (geometry in listOf(false,true)) building(File(args[0]),File(args[1]),geometry)
    } else check(args.isEmpty())
}
