replicate too many open file error. exhaust OS file handle limits
design high thorighput and design low latency producer records

Scenario2:
design a scenario where consumer takes 3 minutes to process batch of recoerds form producer.[paritions limit is 30]
Then bring the time down to 2 minutes, doing everything on sunsumer side 
Now, the left part is producer side. try and change batch size or linger ms setting so that time falls to 10 seconds or to its lowest value
Think of producer compression algo - try with lowest and then highest and then note down the time difference

Scenario3:
spin up your own cluster on kubernetes locaally with your own cluster names etc


notes:
consumer group is actually a rebalancing boundary
if we have another consumer group with different group id, reading forme xact same topic,
a rebalance has zero impact on any other group id or consumer groups

