# Neby — Technical Documentation

**Version:** 1.0  
**Date: 05/05/2026**  
**Author:Prashant Dubey**  
**Status:** Draft

---

## 1. Project Overview

### 1.1 Problem Statement
> The users need to do the login and account creation then they connect to the user that need the internet

### 1.2 Solution Summary
> Neby is the solution of the problem that each chating app need the user account creation and message go through there server, where the Neby is the application going to provide you fully local chat application that we don't save any data about the user, if user once get out of the chat , the whole data is going to get errased. For that we are useing the wifi Lan network , so the device that are connect to same network going to connect with each other and share the needed data between them self and share the data in end to end encryption so no one get the data from the middle.

### 1.3 Key Value Propositions
- 
-
-

### 1.4 Scope
**In Scope:**
- Users connect through the netwrok discover all the nodes
- connect to the nodes
- share of the data between the nodes through the Ip address
- connect the redis cache for message transmission pub/sub

**Out of Scope:**
- 

---

## 2. System Architecture

### 2.1 High Level Architecture Diagram
> Insert architecture diagram here

### 2.2 Components Overview

| Component | Technology | Responsibility |
|---|---|---|
| Mobile App | Java (Android) | |
| Backend Server | Node.js | |
| Message Broker | Redis | |
| Local Storage | Room Database | |

### 2.3 Data Flow
> Describe how data moves through the system from entry to exit

--- User A connected to the wifi
---User A check the Redis if that wifi subnet is mention in the redis
if yes --- join in the list, fetch all the details of the connected nodes
if no -- create one
send the RTS ---> user B
user B ---> accept ---> CTS ---> User A
User A ---> akc()----> User B
User B ---> akc() ---> User A if failed there is a retry method that resend the akc()
reached --> user A ---> user A make the redis pub/sub method , encryption key , both user get keys and chat start

## 3. Network Design

### 3.1 Device Discovery
- How devices detect the local network
  we obser the network connection change and then if wifi found we App know it
- Gateway IP detection
  When Android phone connects to WiFi:

It associates with the router (802.11 handshake)
It requests network configuration via DHCP
The system stores that config inside Android’s networking stack
WifiManager + DhcpInfo simply read that already-stored state
- Subnet derivation
  we know multiple routers provide the same ip , so for the unique id , we have to make the use of the subnet of the router, so we make it unique and only same router devices can connect.
- SSID reading
  for making the unique network name we use ip with subnet_name od router/ networking

### 3.2 Room Key Generation
- Formula for generating the room key
- Example: `room:subnet/CIDR:SSID`
- Collision handling

### 3.3 Device Identity
- Primary identifier: MAC address
- Secondary identifier: IP address
- Username: user-defined at app launch

---

## 4. Redis Data Structure

### 4.1 Room Key
```
Key:    room:{subnet}:{ssid}
Type:   Hash
Fields: devices, created_at, active_groups
TTL:    On last device disconnect
```

### 4.2 Device Data
```
Key:    room:{subnet}:{ssid}:devices:{mac}
Type:   Hash
Fields: mac, current_ip, username, device_name, joined_at
TTL:    On device disconnect
```

### 4.3 1:1 Chat Channel
```
Key:    channel:{hash(userA+userB+salt+timestamp)}
Type:   Pub/Sub channel
TTL:    On both devices disconnect
```

### 4.4 Group
```
Key:    group:{group_id}
Type:   Hash
Fields: group_name, admin_mac, created_at

Key:    group:{group_id}:members
Type:   Hash
Fields: {mac} → {username, joined_at}
```

---

## 5. Handshake Protocol

### 5.1 1:1 Connection (RTS / CTS / ACK)

```
Step 1 — RTS   : Device A → Device B  (Request to connect)
Step 2 — CTS   : Device B → Device A  (Accept + channel_id + DH public value)
Step 3 — ACK   : Device A → Device B  (DH public value)
Step 4         : Both derive shared encryption key independently
Step 5         : Both subscribe to Redis channel
Step 6         : Chat begins
```

**Timeout rule:** X seconds per step, N retries before failure  
**On failure:** Notify user, clean up Redis channel

### 5.2 Group Connection

```
Step 1  : Creator generates group_id, stores in Redis
Step 2  : Creator sends invites to all members
Step 3  : Members accept/decline
Step 4  : Creator distributes group encryption key (encrypted per member)
Step 5  : All accepted members subscribe to group channel
Step 6  : Group chat begins
```

### 5.3 Reconnection Flow (Known Device)

```
Step 1  : Device reconnects to WiFi
Step 2  : App checks local Room DB for known MACs in current room
Step 3  : Found → skip RTS/CTS, reopen channel directly
Step 4  : Not found → full RTS/CTS handshake
```

---

## 6. Encryption

### 6.1 1:1 Chat
- Algorithm: Diffie-Hellman key exchange
- Key never transmitted over network
- Both sides derive identical shared key independently
- Messages encrypted with shared key before sending

### 6.2 Group Chat
- Creator generates symmetric group key
- Key distributed to each member encrypted with their public key
- Each member decrypts with their private key
- Key rotation policy: [define when key rotates]

### 6.3 Library
- Android: Google Tink
- Node.js: [library name]

---

## 7. Node.js Backend Services

### 7.1 Presence Service
- Responsibilities:
- Redis operations:
- Events emitted:

### 7.2 Handshake Service
- Responsibilities:
- Redis operations:
- Events emitted:

### 7.3 Message Relay Service
- Responsibilities:
- Redis operations:
- Events emitted:

### 7.4 Group Service
- Responsibilities:
- Redis operations:
- Events emitted:

---

## 8. Android App Components

### 8.1 Network Manager
- Reads SSID, gateway, subnet, MAC on WiFi connect
- Monitors network changes via BroadcastReceiver
- Derives room key

### 8.2 Handshake Manager
- Sends and receives RTS / CTS / ACK
- Manages DH key exchange
- Timeout and retry logic
- Stores known MACs to Room DB

### 8.3 Chat Manager
- Sends/receives messages over WebSocket
- Encrypts before sending, decrypts on receive
- Saves messages to Room DB if permitted

### 8.4 Group Manager
- Group creation and invite flow
- Group key receipt and storage
- Member join/leave handling

---

## 9. Local Storage (Room Database)

### 9.1 Tables

**known_devices**
| Column | Type | Description |
|---|---|---|
| mac | TEXT (PK) | Device MAC address |
| username | TEXT | Last known username |
| last_seen | INTEGER | Timestamp |
| ssid | TEXT | Network where seen |

**chat_messages**
| Column | Type | Description |
|---|---|---|
| id | INTEGER (PK) | Auto increment |
| channel_id | TEXT | Redis channel / group id |
| sender_mac | TEXT | Sender MAC |
| content | BLOB | Encrypted message content |
| timestamp | INTEGER | Unix timestamp |
| is_group | INTEGER | 0 = 1:1, 1 = group |

**groups**
| Column | Type | Description |
|---|---|---|
| group_id | TEXT (PK) | Group identifier |
| group_name | TEXT | Display name |
| admin_mac | TEXT | Creator MAC |
| encryption_key | BLOB | Locally stored group key |
| last_active | INTEGER | Timestamp |

---

## 10. API / WebSocket Events

### 10.1 Device → Server

| Event | Payload | Description |
|---|---|---|
| `device:join` | mac, ip, username, room_key | Device joins network |
| `device:leave` | mac, room_key | Device leaves network |
| `rts:send` | from_mac, to_mac, room_key | Send connection request |
| `cts:send` | from_mac, to_mac, channel_id, dh_public | Accept connection |
| `ack:send` | from_mac, to_mac, dh_public | Confirm key exchange |
| `message:send` | channel_id, encrypted_payload | Send message |
| `group:create` | group_name, member_macs | Create group |
| `group:invite` | group_id, to_mac | Invite to group |

### 10.2 Server → Device

| Event | Payload | Description |
|---|---|---|
| `room:update` | devices[] | Updated device list for room |
| `rts:receive` | from_mac, username | Incoming connection request |
| `cts:receive` | channel_id, dh_public | Connection accepted |
| `ack:receive` | dh_public | Key exchange confirmed |
| `message:receive` | channel_id, encrypted_payload | Incoming message |
| `group:invite:receive` | group_id, group_name, from_mac | Group invite received |
| `device:joined` | mac, username | New device in room |
| `device:left` | mac, username | Device left room |

---

## 11. Security Considerations

| Concern | Approach |
|---|---|
| Key exchange exposure | DH — key never transmitted |
| Channel ID guessing | Hashed with random salt + timestamp |
| Unauthorized Redis subscribe | Channel IDs are unguessable |
| Message interception | End-to-end encrypted, server only relays |
| Replay attacks | Timestamp included in channel ID generation |
| Group key exposure | Distributed encrypted per-member |

---

## 12. Known Limitations

- Devices must be on the same WiFi network to communicate
- Redis instance must be reachable by all devices
- If server goes down, active chats are interrupted
- Group key rotation on member leave not implemented in v1
- iOS not supported (out of scope)

---

## 13. Future Considerations

-
-
-

---

## 14. Glossary

| Term | Definition |
|---|---|
| RTS | Request To Send — connection initiation signal |
| CTS | Clear To Send — connection acceptance signal |
| ACK | Acknowledgement — confirmation signal |
| DH | Diffie-Hellman — key exchange algorithm |
| Room Key | Redis key derived from subnet + SSID |
| Channel ID | Unique Redis pub/sub channel for a 1:1 or group chat |
| MAC Address | Hardware identifier used as primary device identity |

---

## 15. Revision History

| Version | Date | Author | Changes |
|---|---|---|---|
| 1.0 | | | Initial draft |
| | | | |
